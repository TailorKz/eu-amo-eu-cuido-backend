package com.ipora.api.controller;

import com.ipora.api.config.Perfis;
import com.ipora.api.config.UsuarioAtual;
import com.ipora.api.domain.CanalNotificacao;
import com.ipora.api.domain.Cidadao;
import com.ipora.api.domain.CidadaoResponseDTO;
import com.ipora.api.dto.CidadaoCadastroRequest;
import com.ipora.api.dto.CidadaoLoginRequest;
import com.ipora.api.dto.CidadaoResumoDTO;
import com.ipora.api.dto.RecuperarSenhaAlterarRequest;
import com.ipora.api.service.OtpNotificacaoService;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.ResponseEntity;
import com.ipora.api.repository.CidadaoRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/cidadaos")
@Validated
public class CidadaoController {

    // Versão vigente dos Termos de Uso e da Política de Privacidade. Usada como
    // default quando o app não informa (compatibilidade com versões antigas).
    private static final String VERSAO_TERMOS = "2.1";

    @Autowired
    private CidadaoRepository repository;

    //  INJETA A FACHADA DE NOTIFICAÇÃO DE OTP (WHATSAPP / SMS)
    @Autowired
    private OtpNotificacaoService otpNotificacaoService;

    @Autowired
    private com.ipora.api.repository.SolicitacaoRepository solicitacaoRepository;

    // MÉTODO PARA GERAR O CÓDIGO ALEATÓRIO (criptograficamente seguro)
    private static final java.security.SecureRandom SECURE_RANDOM = new java.security.SecureRandom();

    private String gerarCodigoVerificacao() {
        return String.format("%04d", SECURE_RANDOM.nextInt(10000));
    }

    /**
     * Extrai o IP real do cliente. Quando o app passa por um proxy/load balancer
     * (ex: Railway), o IP remoto chega no header X-Forwarded-For; caso contrário
     * usamos o remoteAddr direto da conexão.
     */
    private String extrairIp(HttpServletRequest request) {
        String encaminhado = request.getHeader("X-Forwarded-For");
        if (encaminhado != null && !encaminhado.isBlank()) {
            return encaminhado.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * Preenche os campos de aceite dos termos em um cadastro novo. Só grava prova
     * quando o request indica aceite explícito. Se o app mandar versão e data,
     * elas são aproveitadas; senão usamos a versão vigente e o instante atual.
     */
    private void preencherAceiteTermos(Cidadao cidadao, HttpServletRequest request) {
        if (!Boolean.TRUE.equals(cidadao.getTermosAceito())) {
            return;
        }

        String versao = cidadao.getVersaoTermos();
        cidadao.setVersaoTermos((versao == null || versao.isBlank()) ? VERSAO_TERMOS : versao);

        LocalDateTime data = cidadao.getDataAceiteTermos();
        cidadao.setDataAceiteTermos(data == null ? LocalDateTime.now() : data);

        cidadao.setIpAceiteTermos(extrairIp(request));
    }

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @Autowired
    private com.ipora.api.service.TokenService tokenService;

    private final Map<String, Bucket> cacheRateLimit = new ConcurrentHashMap<>();

    private final Map<String, Bucket> cacheRateLimitLogin = new ConcurrentHashMap<>();

    /**
     * Bloqueia IDOR nas rotas de perfil: o usuario autenticado so pode mexer no
     * proprio cadastro. A unica excecao e o SUPER_ADMIN, que administra todos.
     */
    private boolean podeModificarUsuario(Long id) {
        if (id == null) {
            return false;
        }
        Long meuId = UsuarioAtual.id();
        if (meuId != null && meuId.equals(id)) {
            return true;
        }
        return "SUPER_ADMIN".equals(UsuarioAtual.perfil());
    }

    private Bucket criarBucketLogin() {
        // Limite de 5 tentativas de login a cada 15 minutos por telefone
        Bandwidth limit = Bandwidth.classic(5, Refill.greedy(5, Duration.ofMinutes(15)));
        return Bucket.builder().addLimit(limit).build();
    }

    private Bucket criarNovoBucket() {
        // Limite máximo de 3 disparos por hora por telefone
        Bandwidth limit = Bandwidth.classic(3, Refill.greedy(3, Duration.ofHours(1)));
        return Bucket.builder().addLimit(limit).build();
    }

    //  ROTA ANTIGA: Gera OTP para Cadastro via SMS (mantida por compatibilidade)
    @PostMapping("/enviar-otp-cadastro")
    public ResponseEntity<?> enviarOtpCadastro(
            @RequestParam String telefone,
            @RequestParam(required = false, defaultValue = "WHATSAPP") String canal) {

        Bucket bucket = cacheRateLimit.computeIfAbsent(telefone, k -> criarNovoBucket());
        if (!bucket.tryConsume(1)) {
            return ResponseEntity.status(429).body("Muitas tentativas. Aguarde 1 hora para pedir outro SMS.");
        }

        String codigo = gerarCodigoVerificacao();

        // Dispara o código OTP no canal solicitado (WhatsApp por padrão)
        otpNotificacaoService.enviarCodigo(telefone, codigo, CanalNotificacao.fromString(canal));

        // COMPATIBILIDADE BACKWARD: o app antigo (publicado nas lojas) ainda
        // espera `response.data.codigo` para validar o OTP localmente. Manter o
        // codigo no corpo evita quebrar quem ainda nao atualizou o app.
        // O app novo usa /v2/enviar-otp-cadastro, que NAO devolve o codigo e
        // valida o OTP no servidor (ver /v2/validar-otp-cadastro).
        return ResponseEntity.ok(Map.of("codigo", codigo));
    }

    // ==========================================
    // ROTAS V2 (SEGURAS) PARA O APP NOVO
    // ==========================================
    //
    // O app novo NAO recebe o codigo OTP no corpo da resposta. Em vez disso, o
    // codigo fica guardado em memoria (mesmo padrao dos buckets de rate limit)
    // e e validado no servidor via /v2/validar-otp-cadastro. Durante o cadastro
    // o cidadao ainda NAO existe no banco, entao nao ha como usar a coluna
    // `codigoVerificacao` (que e usada nos fluxos de recuperacao de senha e
    // troca de numero, onde o usuario ja esta cadastrado).

    //  OTP de cadastro guardado em memoria (telefone -> codigo + expiracao)
    private record OtpCadastro(String codigo, java.time.LocalDateTime expiracao) {}

    private final Map<String, OtpCadastro> cacheOtpCadastro = new ConcurrentHashMap<>();

    //  Bucket separado para a validacao de OTP (impede brute force no codigo)
    private final Map<String, Bucket> cacheRateLimitValidacao = new ConcurrentHashMap<>();

    private Bucket criarBucketValidacao() {
        // Limite de 5 tentativas de validacao de OTP a cada 15 minutos por telefone
        Bandwidth limit = Bandwidth.classic(5, Refill.greedy(5, Duration.ofMinutes(15)));
        return Bucket.builder().addLimit(limit).build();
    }

    //  ROTA NOVA (segura): gera OTP para cadastro sem devolver o codigo no corpo
    @PostMapping("/v2/enviar-otp-cadastro")
    public ResponseEntity<?> enviarOtpCadastroV2(
            @RequestParam String telefone,
            @RequestParam(required = false, defaultValue = "WHATSAPP") String canal) {

        // Mesmo rate limit do endpoint antigo (evita burlar o limite trocando de rota)
        Bucket bucket = cacheRateLimit.computeIfAbsent(telefone, k -> criarNovoBucket());
        if (!bucket.tryConsume(1)) {
            return ResponseEntity.status(429).body("Muitas tentativas. Aguarde 1 hora para pedir outro SMS.");
        }

        String codigo = gerarCodigoVerificacao();

        // Guarda o OTP em memoria com expiracao de 10 minutos. O codigo so pode
        // ser confirmado uma vez (e removido na validacao).
        cacheOtpCadastro.put(telefone, new OtpCadastro(codigo, java.time.LocalDateTime.now().plusMinutes(10)));

        // Dispara o código OTP no canal solicitado (WhatsApp por padrão)
        otpNotificacaoService.enviarCodigo(telefone, codigo, CanalNotificacao.fromString(canal));

        // SEGURANCA: nao devolve o codigo no corpo. A validacao e feita no
        // servidor em /v2/validar-otp-cadastro.
        return ResponseEntity.ok().build();
    }

    //  ROTA NOVA (segura): valida o OTP de cadastro no servidor
    @PostMapping("/v2/validar-otp-cadastro")
    public ResponseEntity<?> validarOtpCadastroV2(@RequestParam String telefone, @RequestParam String codigo) {

        // Rate limit especifico para impedir brute force no codigo OTP
        Bucket bucket = cacheRateLimitValidacao.computeIfAbsent(telefone, k -> criarBucketValidacao());
        if (!bucket.tryConsume(1)) {
            return ResponseEntity.status(429).body("Muitas tentativas. Aguarde 15 minutos para tentar de novo.");
        }

        OtpCadastro otp = cacheOtpCadastro.get(telefone);

        // Nenhum codigo foi solicitado para este telefone (ou ja foi consumido)
        if (otp == null) {
            return ResponseEntity.status(401).body("Código inválido ou expirado.");
        }

        // Expirado
        if (otp.expiracao().isBefore(java.time.LocalDateTime.now())) {
            cacheOtpCadastro.remove(telefone);
            return ResponseEntity.status(401).body("Código inválido ou expirado.");
        }

        // Nao bate com o codigo digitado
        if (!otp.codigo().equals(codigo)) {
            return ResponseEntity.status(401).body("Código inválido ou expirado.");
        }

        // Codigo valido e de uso unico: remove para nao ser reutilizado
        cacheOtpCadastro.remove(telefone);

        return ResponseEntity.ok().build();
    }

    @PostMapping("/cadastrar")
    public ResponseEntity<?> cadastrarPeloApp(@Valid @RequestBody CidadaoCadastroRequest novoCidadao, HttpServletRequest request) {

        var existenteOpt = repository.findByTelefoneAndCidade(novoCidadao.getTelefone(), novoCidadao.getCidade());

        if (existenteOpt.isPresent()) {
            Cidadao existente = existenteOpt.get();

            if (existente.getBloqueado() != null && existente.getBloqueado()) {
                return ResponseEntity.status(403).body("Acesso bloqueado pela administração.");
            }

            if (existente.getSenha() == null || existente.getSenha().isEmpty()) {
                // Atualiza o esqueleto com os dados reais que digitou no app
                existente.setNome(novoCidadao.getNome());
                existente.setSenha(passwordEncoder.encode(novoCidadao.getSenha()));
                preencherAceiteTermos(existente, request);
                repository.save(existente);

                // --- CORREÇÃO: GERA O TOKEN PARA O USUÁRIO LOGAR DIRETO ---
                String tokenGerado = tokenService.gerarToken(existente);
                CidadaoResponseDTO usuarioSeguro = new CidadaoResponseDTO(existente);
                usuarioSeguro.setToken(tokenGerado);

                return ResponseEntity.ok(usuarioSeguro);
            } else {
                return ResponseEntity.badRequest().body("Número já cadastrado.");
            }
        }

        // SE NÃO EXISTE NA LISTA, É UM CIDADÃO COMUM
        Cidadao cidadao = new Cidadao();
        cidadao.setNome(novoCidadao.getNome());
        cidadao.setTelefone(novoCidadao.getTelefone());
        cidadao.setCidade(novoCidadao.getCidade());
        cidadao.setTermosAceito(novoCidadao.getTermosAceito());
        cidadao.setVersaoTermos(novoCidadao.getVersaoTermos());
        cidadao.setPerfil("CIDADÃO");
        cidadao.setSenha(passwordEncoder.encode(novoCidadao.getSenha()));
        preencherAceiteTermos(cidadao, request);
        repository.save(cidadao);

        // --- CORREÇÃO: GERA O TOKEN PARA O USUÁRIO LOGAR DIRETO ---
        String tokenGerado = tokenService.gerarToken(cidadao);
        CidadaoResponseDTO usuarioSeguro = new CidadaoResponseDTO(cidadao);
        usuarioSeguro.setToken(tokenGerado);

        return ResponseEntity.ok(usuarioSeguro);
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody CidadaoLoginRequest dadosLogin) {
        // 1. TRAVA DE SEGURANÇA (Rate Limit)
        Bucket bucket = cacheRateLimitLogin.computeIfAbsent(dadosLogin.getTelefone(), k -> criarBucketLogin());
        if (!bucket.tryConsume(1)) {
            return ResponseEntity.status(429).body("Muitas tentativas de login fracassadas. Por segurança, aguarde 15 minutos.");
        }

        // 2. Lógica normal de autenticação
        var cidadaoOpt = repository.findByTelefoneAndCidade(dadosLogin.getTelefone(), dadosLogin.getCidade());
        if (cidadaoOpt.isPresent()) {
            Cidadao cidadao = cidadaoOpt.get();

            if (cidadao.getBloqueado() != null && cidadao.getBloqueado()) {
                return ResponseEntity.status(403).body("Usuário bloqueado pela administração.");
            }

            if (passwordEncoder.matches(dadosLogin.getSenha(), cidadao.getSenha())) {
                // Se a senha está correta, reseta o bucket para ele não ser punido futuramente
                cacheRateLimitLogin.remove(dadosLogin.getTelefone());

                // Gera o Token JWT
                String tokenGerado = tokenService.gerarToken(cidadao);
                CidadaoResponseDTO usuarioSeguro = new CidadaoResponseDTO(cidadao);
                usuarioSeguro.setToken(tokenGerado);

                return ResponseEntity.ok(usuarioSeguro);
            }
        }
        return ResponseEntity.status(401).body("Número de celular ou senha incorretos.");
    }

    // ==========================================
    // ACEITE DE TERMOS DE USO E POLÍTICA DE PRIVACIDADE
    // ==========================================
    // Rota autenticada para registrar o aceite dos termos por um usuário já
    // logado (ex: quando a versão dos termos foi atualizada após o cadastro).
    // Só o próprio usuário (ou SUPER_ADMIN) pode aceitar, bloqueando IDOR.
    @PostMapping("/{id}/aceitar-termos")
    public ResponseEntity<?> aceitarTermos(
            @PathVariable Long id,
            @RequestParam(required = false) String versao,
            HttpServletRequest request) {

        if (!podeModificarUsuario(id)) {
            return ResponseEntity.status(403).build();
        }

        var cidadaoOpt = repository.findById(id);
        if (cidadaoOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        Cidadao cidadao = cidadaoOpt.get();
        cidadao.setTermosAceito(true);
        cidadao.setDataAceiteTermos(LocalDateTime.now());
        cidadao.setVersaoTermos((versao == null || versao.isBlank()) ? VERSAO_TERMOS : versao);
        cidadao.setIpAceiteTermos(extrairIp(request));
        repository.save(cidadao);

        CidadaoResponseDTO usuarioSeguro = new CidadaoResponseDTO(cidadao);
        return ResponseEntity.ok(usuarioSeguro);
    }

    //  Edição do nome no perfil do app. Só o próprio usuário (ou SUPER_ADMIN)
    // pode alterar; valida nome completo (2 palavras), como no cadastro.
    @PutMapping("/{id}/nome")
    public ResponseEntity<?> atualizarNome(
            @PathVariable Long id,
            @RequestBody Map<String, String> corpo) {

        if (!podeModificarUsuario(id)) {
            return ResponseEntity.status(403).build();
        }

        var cidadaoOpt = repository.findById(id);
        if (cidadaoOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        String nome = corpo.get("nome");
        if (nome == null || nome.isBlank()) {
            return ResponseEntity.badRequest().body("Nome é obrigatório.");
        }

        String nomeNormalizado = nome.trim();
        String[] palavras = nomeNormalizado.split("\\s+");
        if (nomeNormalizado.length() < 3 || palavras.length < 2) {
            return ResponseEntity.badRequest().body("Digite o nome completo (nome e sobrenome).");
        }

        Cidadao cidadao = cidadaoOpt.get();
        cidadao.setNome(nomeNormalizado);
        repository.save(cidadao);

        return ResponseEntity.ok(new CidadaoResponseDTO(cidadao));
    }

    //  Atualização de Cargo/Setor
    @GetMapping("/{id}/refresh")
    public ResponseEntity<CidadaoResponseDTO> refreshToken(@PathVariable Long id) {
        // IDOR: sem esta conferencia, qualquer usuario autenticado trocava o id
        // na URL e recebia um JWT novo valido como se fosse outra pessoa.
        if (!podeModificarUsuario(id)) {
            return ResponseEntity.status(403).build();
        }

        // 1. Busca o cidadão no banco de dados para ter as permissões e setores mais recentes
        var cidadaoOpt = repository.findById(id);
        if (cidadaoOpt.isEmpty()) {
            return ResponseEntity.status(404).build();
        }

        Cidadao cidadaoAtualizado = cidadaoOpt.get();

        // 2. Trava de segurança (caso o admin tenha bloqueado a pessoa)
        if (cidadaoAtualizado.getBloqueado() != null && cidadaoAtualizado.getBloqueado()) {
            return ResponseEntity.status(403).build();
        }

        // 3. Gera um novo Token JWT
        String novoToken = tokenService.gerarToken(cidadaoAtualizado);

        // 4. Devolve o DTO seguro (exatamente como no login)
        CidadaoResponseDTO usuarioSeguro = new CidadaoResponseDTO(cidadaoAtualizado);
        usuarioSeguro.setToken(novoToken);

        return ResponseEntity.ok(usuarioSeguro);
    }

    // Lista de cidadaos da cidade, devolvida como DTO resumido (sem dados
    // sensiveis) e ja ordenada por data de cadastro DESC. O app mobile NUNCA
    // chama esta rota, entao travar aqui nao afeta ninguem.
    @PreAuthorize(Perfis.EQUIPE)
    @GetMapping("/cidade/{cidade}")
    public ResponseEntity<List<CidadaoResumoDTO>> listarPorCidade(@PathVariable String cidade) {
        List<CidadaoResumoDTO> resumo = repository.findByCidade(cidade).stream()
                .sorted(Comparator.comparing(Cidadao::getDataCadastro,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(CidadaoResumoDTO::new)
                .toList();
        return ResponseEntity.ok(resumo);
    }

    // Rota para o Painel Web (Super Admin) - Promover/Alterar o cargo de um usuário
    @PreAuthorize(Perfis.SUPER_ADMIN)
    @PutMapping("/{id}/perfil")
    public ResponseEntity<?> atualizarPerfil(
            @PathVariable Long id,
            @RequestBody Cidadao dadosAtualizados) {

        var cidadaoOpt = repository.findById(id);
        if(cidadaoOpt.isPresent()){
            Cidadao cidadao = cidadaoOpt.get();
            cidadao.setPerfil(dadosAtualizados.getPerfil());
            cidadao.setSetorAtuacao(dadosAtualizados.getSetorAtuacao());
            return ResponseEntity.ok(repository.save(cidadao));
        }
        return ResponseEntity.notFound().build();
    }

    // ==========================================
    // ROTAS DE SEGURANÇA (PERFIL DO APP LOGADO)
    // ==========================================

    @PostMapping("/{id}/solicitar-codigo")
    public ResponseEntity<Void> solicitarCodigoVerificacao(
            @PathVariable Long id,
            @RequestParam String tipo, // "SENHA" ou "NUMERO"
            @RequestParam(required = false) String novoNumero,
            @RequestParam(required = false, defaultValue = "WHATSAPP") String canal) {

        if (!podeModificarUsuario(id)) {
            return ResponseEntity.status(403).build();
        }

        var cidadaoOpt = repository.findById(id);
        if(cidadaoOpt.isEmpty()) return ResponseEntity.notFound().build();

        Cidadao cidadao = cidadaoOpt.get();

        String codigoGerado = gerarCodigoVerificacao();
        cidadao.setCodigoVerificacao(codigoGerado);
        cidadao.setExpiracaoCodigo(java.time.LocalDateTime.now().plusMinutes(10));
        repository.save(cidadao);

        //  USA O TWILIO PARA ENVIAR O CÓDIGO NO CANAL SOLICITADO
        String numeroDestino = tipo.equals("NUMERO") ? novoNumero : cidadao.getTelefone();
        otpNotificacaoService.enviarCodigo(numeroDestino, codigoGerado, CanalNotificacao.fromString(canal));

        return ResponseEntity.ok().build();
    }

    @PutMapping("/{id}/alterar-senha")
    public ResponseEntity<String> alterarSenha(
            @PathVariable Long id,
            @RequestParam String codigo,
            @RequestParam String novaSenha) {

        if (!podeModificarUsuario(id)) {
            return ResponseEntity.status(403).build();
        }

        var cidadaoOpt = repository.findById(id);
        if(cidadaoOpt.isEmpty()) return ResponseEntity.notFound().build();
        Cidadao cidadao = cidadaoOpt.get();

        if (cidadao.getCodigoVerificacao() != null && cidadao.getCodigoVerificacao().equals(codigo)) {
            if (cidadao.getExpiracaoCodigo() != null && cidadao.getExpiracaoCodigo().isBefore(java.time.LocalDateTime.now())) {
                return ResponseEntity.status(401).body("Código expirado.");
            }
            cidadao.setSenha(passwordEncoder.encode(novaSenha));
            cidadao.setCodigoVerificacao(null);
            cidadao.setExpiracaoCodigo(null);
            repository.save(cidadao);
            return ResponseEntity.ok("Senha alterada com sucesso.");
        }
        return ResponseEntity.badRequest().body("Código inválido.");
    }

    @PutMapping("/{id}/alterar-senha-direta")
    public ResponseEntity<String> alterarSenhaDireta(
            @PathVariable Long id,
            @RequestParam String novaSenha) {

        if (!podeModificarUsuario(id)) {
            return ResponseEntity.status(403).build();
        }

        var cidadaoOpt = repository.findById(id);
        if (cidadaoOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        Cidadao cidadao = cidadaoOpt.get();
        cidadao.setSenha(passwordEncoder.encode(novaSenha));
        repository.save(cidadao);

        return ResponseEntity.ok("Senha alterada com sucesso.");
    }

    @PostMapping("/{id}/verificar-senha")
    public ResponseEntity<Boolean> verificarSenhaAtual(
            @PathVariable Long id,
            @RequestBody String senhaDigitada) {

        if (!podeModificarUsuario(id)) {
            return ResponseEntity.status(403).build();
        }

        var cidadaoOpt = repository.findById(id);
        if (cidadaoOpt.isPresent()) {
            Cidadao cidadao = cidadaoOpt.get();
            // CORREÇÃO: compara o texto digitado com o hash BCrypt, e não o
            // hash gravado com a senha em texto puro (nunca batia).
            if (passwordEncoder.matches(senhaDigitada, cidadao.getSenha())) {
                return ResponseEntity.ok(true);
            }
        }
        return ResponseEntity.status(401).body(false);
    }

    @PutMapping("/{id}/alterar-numero")
    public ResponseEntity<CidadaoResponseDTO> alterarNumero(
            @PathVariable Long id,
            @RequestParam String codigo,
            @RequestParam String novoNumero) {

        if (!podeModificarUsuario(id)) {
            return ResponseEntity.status(403).build();
        }

        var cidadaoOpt = repository.findById(id);
        if(cidadaoOpt.isEmpty()) return ResponseEntity.notFound().build();
        Cidadao cidadao = cidadaoOpt.get();

        if (cidadao.getCodigoVerificacao() != null && cidadao.getCodigoVerificacao().equals(codigo)) {
            if (cidadao.getExpiracaoCodigo() != null && cidadao.getExpiracaoCodigo().isBefore(java.time.LocalDateTime.now())) {
                return ResponseEntity.status(401).build();
            }
            cidadao.setTelefone(novoNumero);
            cidadao.setCodigoVerificacao(null);
            cidadao.setExpiracaoCodigo(null);
            Cidadao salvo = repository.save(cidadao);

            // NAO expoe a entidade JPA (pushToken, codigoVerificacao etc.).
            // Devolve um token novo valido, igual ao /login e /cadastrar, para o
            // app atualizar a sessao sem quebrar o access token ja armazenado.
            CidadaoResponseDTO usuarioSeguro = new CidadaoResponseDTO(salvo);
            usuarioSeguro.setToken(tokenService.gerarToken(salvo));
            return ResponseEntity.ok(usuarioSeguro);
        }
        return ResponseEntity.badRequest().build();
    }

    @DeleteMapping("/{id}/excluir-conta")
    public ResponseEntity<Void> excluirConta(
            @PathVariable Long id,
            @RequestParam String codigo) {

        if (!podeModificarUsuario(id)) {
            return ResponseEntity.status(403).build();
        }

        var cidadaoOpt = repository.findById(id);
        if(cidadaoOpt.isEmpty()) return ResponseEntity.notFound().build();
        Cidadao cidadao = cidadaoOpt.get();

        if (cidadao.getCodigoVerificacao() != null && cidadao.getCodigoVerificacao().equals(codigo)) {
            repository.delete(cidadao);
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.badRequest().build();
    }

    @PutMapping("/{id}/push-token")
    public ResponseEntity<Void> salvarPushToken(
            @PathVariable Long id,
            @RequestBody String token) {

        if (!podeModificarUsuario(id)) {
            return ResponseEntity.status(403).build();
        }

        var cidadaoOpt = repository.findById(id);
        if(cidadaoOpt.isPresent()) {
            Cidadao cidadao = cidadaoOpt.get();
            cidadao.setPushToken(token);
            repository.save(cidadao);
            return ResponseEntity.ok().build();
        }
        return ResponseEntity.notFound().build();
    }

    // ==========================================
    // ROTAS PARA O "ESQUECI A SENHA" (APP DESLOGADO)
    // ==========================================

    @PostMapping("/recuperar-senha/solicitar")
    public ResponseEntity<?> solicitarCodigoRecuperacao(
            @RequestParam String telefone,
            @RequestParam String cidade,
            @RequestParam(required = false, defaultValue = "WHATSAPP") String canal) {

        // --- INÍCIO DA TRAVA DE SEGURANÇA ---
        Bucket bucket = cacheRateLimit.computeIfAbsent(telefone, k -> criarNovoBucket());
        if (!bucket.tryConsume(1)) {
            return ResponseEntity.status(429).body("Muitas tentativas. Aguarde 1 hora para pedir outro SMS.");
        }
        var cidadaoOpt = repository.findByTelefoneAndCidade(telefone, cidade);
        if (cidadaoOpt.isEmpty()) {
            return ResponseEntity.badRequest().body("Usuário não encontrado.");
        }

        Cidadao cidadao = cidadaoOpt.get();

        if (cidadao.getBloqueado() != null && cidadao.getBloqueado()) {
            return ResponseEntity.status(403).body("Acesso bloqueado pela administração.");
        }

        String codigo = gerarCodigoVerificacao();

        cidadao.setCodigoVerificacao(codigo);
        cidadao.setExpiracaoCodigo(java.time.LocalDateTime.now().plusMinutes(10));
        repository.save(cidadao);

        //  DISPARA O CÓDIGO VIA TWILIO NO CANAL SOLICITADO
        otpNotificacaoService.enviarCodigo(cidadao.getTelefone(), codigo, CanalNotificacao.fromString(canal));
        return ResponseEntity.ok().build();
    }

    @PutMapping("/recuperar-senha/alterar")
    public ResponseEntity<?> recuperarSenhaComCodigo(
            @RequestParam String telefone,
            @RequestParam String cidade,
            @RequestParam String codigo,
            @Valid @RequestBody RecuperarSenhaAlterarRequest corpo) {

        // Mesmo rate limit do /recuperar-senha/solicitar (3 disparos/hora por telefone).
        Bucket bucket = cacheRateLimit.computeIfAbsent(telefone, k -> criarNovoBucket());
        if (!bucket.tryConsume(1)) {
            return ResponseEntity.status(429).body("Muitas tentativas. Aguarde 1 hora para tentar novamente.");
        }

        var cidadaoOpt = repository.findByTelefoneAndCidade(telefone, cidade);
        if (cidadaoOpt.isEmpty()) return ResponseEntity.badRequest().build();

        Cidadao cidadao = cidadaoOpt.get();

        if (cidadao.getCodigoVerificacao() == null || !cidadao.getCodigoVerificacao().equals(codigo)) {
            return ResponseEntity.status(401).body("Código inválido.");
        }
        if (cidadao.getExpiracaoCodigo().isBefore(java.time.LocalDateTime.now())) {
            return ResponseEntity.status(401).body("Código expirado.");
        }

        cidadao.setSenha(passwordEncoder.encode(corpo.getNovaSenha()));
        cidadao.setCodigoVerificacao(null);
        cidadao.setExpiracaoCodigo(null);
        repository.save(cidadao);

        return ResponseEntity.ok().build();
    }

    //  Valida se o código SMS está correto ANTES de deixar o usuário digitar a nova senha
    @PostMapping("/recuperar-senha/validar-codigo")
    public ResponseEntity<?> validarCodigoRecuperacao(
            @RequestParam String telefone,
            @RequestParam String cidade,
            @RequestParam String codigo) {

        // Mesmo rate limit do /recuperar-senha/solicitar (3 disparos/hora por telefone),
        // impedindo brute force na validacao do codigo.
        Bucket bucket = cacheRateLimit.computeIfAbsent(telefone, k -> criarNovoBucket());
        if (!bucket.tryConsume(1)) {
            return ResponseEntity.status(429).body("Muitas tentativas. Aguarde 1 hora para tentar novamente.");
        }

        var cidadaoOpt = repository.findByTelefoneAndCidade(telefone, cidade);
        if (cidadaoOpt.isEmpty()) return ResponseEntity.badRequest().build();

        Cidadao cidadao = cidadaoOpt.get();

        if (cidadao.getCodigoVerificacao() == null || !cidadao.getCodigoVerificacao().equals(codigo)) {
            return ResponseEntity.status(401).body("Código inválido.");
        }
        if (cidadao.getExpiracaoCodigo().isBefore(java.time.LocalDateTime.now())) {
            return ResponseEntity.status(401).body("Código expirado.");
        }

        return ResponseEntity.ok().build();
    }

    @PreAuthorize(Perfis.SUPER_ADMIN)
    @DeleteMapping("/admin-excluir/{id}")
    public ResponseEntity<?> excluirContaPeloAdmin(@PathVariable Long id) {

        var cidadaoOpt = repository.findById(id);
        if (cidadaoOpt.isPresent()) {
            Cidadao cidadao = cidadaoOpt.get();
            repository.delete(cidadao);
            return ResponseEntity.ok().build();
        }
        return ResponseEntity.notFound().build();
    }

    @PreAuthorize(Perfis.SUPER_ADMIN)
    @PostMapping("/admin-criar")
    public ResponseEntity<?> criarContaDiretaPeloAdmin(
            @RequestBody Cidadao novoCidadao) {

        var existente = repository.findByTelefoneAndCidade(novoCidadao.getTelefone(), novoCidadao.getCidade());
        if (existente.isPresent()) {
            return ResponseEntity.badRequest().body("Este número já está cadastrado nesta cidade.");
        }

        if (novoCidadao.getPerfil() == null || novoCidadao.getPerfil().isEmpty()) {
            novoCidadao.setPerfil("CIDADÃO");
        }
        novoCidadao.setSenha(passwordEncoder.encode(novoCidadao.getSenha()));
        Cidadao salvo = repository.save(novoCidadao);

        // NAO expoe a entidade JPA (pushToken, codigoVerificacao, hash etc.).
        return ResponseEntity.ok(new CidadaoResponseDTO(salvo));
    }

    @PreAuthorize(Perfis.SUPER_ADMIN)
    @PostMapping("/admin-pre-aprovar")
    public ResponseEntity<?> preAprovarNumero(
            @RequestBody Cidadao vip) {

        // Cria o esqueleto (nome e senha ficam vazios/nulos)
        Cidadao novoVip = new Cidadao();
        novoVip.setTelefone(vip.getTelefone());
        novoVip.setCidade(vip.getCidade());
        novoVip.setPerfil(vip.getPerfil());
        novoVip.setSetorAtuacao(vip.getSetorAtuacao());

        repository.save(novoVip);
        return ResponseEntity.ok().build();
    }

    //  ROTA PARA BANIR/DESBANIR USUÁRIO
    @PreAuthorize(Perfis.SUPER_ADMIN)
    @PutMapping("/{id}/bloquear")
    public ResponseEntity<?> alternarBloqueioUsuario(
            @PathVariable Long id,
            @RequestParam boolean bloquear) {

        var cidadaoOpt = repository.findById(id);
        if (cidadaoOpt.isPresent()) {
            Cidadao cidadao = cidadaoOpt.get();
            cidadao.setBloqueado(bloquear);
            if (bloquear) cidadao.setPushToken(null);
            repository.save(cidadao);
            return ResponseEntity.ok().build();
        }
        return ResponseEntity.notFound().build();
    }

    // Promover um cidadão já existente a um cargo (Usado no "Adicionar Membro")
    @PreAuthorize(Perfis.SUPER_ADMIN)
    @PutMapping("/promover-por-telefone")
    public ResponseEntity<?> promoverPorTelefone(
            @RequestParam String telefone,
            @RequestParam String cidade,
            @RequestParam String perfil,
            @RequestParam String setorAtuacao) {

        var cidadaoOpt = repository.findByTelefoneAndCidade(telefone, cidade);

        if (cidadaoOpt.isPresent()) {
            Cidadao cidadao = cidadaoOpt.get();

            // Verifica se está banido
            if (cidadao.getBloqueado() != null && cidadao.getBloqueado()) {
                return ResponseEntity.status(403).body("Este utilizador está banido.");
            }

            cidadao.setPerfil(perfil);
            cidadao.setSetorAtuacao(setorAtuacao);
            Cidadao salvo = repository.save(cidadao);

            // NAO expoe a entidade JPA (pushToken, codigoVerificacao, hash etc.).
            return ResponseEntity.ok(new CidadaoResponseDTO(salvo));
        }

        // Retorna erro se o cidadão não existir na base de dados
        return ResponseEntity.status(404).body("Utilizador não encontrado.");
    }
}