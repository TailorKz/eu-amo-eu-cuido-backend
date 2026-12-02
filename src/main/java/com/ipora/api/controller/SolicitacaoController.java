package com.ipora.api.controller;

import com.ipora.api.config.Perfis;
import com.ipora.api.config.UsuarioAtual;
import com.ipora.api.domain.Cidadao;
import com.ipora.api.dto.MetricaSetorDTO;
import com.ipora.api.domain.LeituraMensagem;
import com.ipora.api.domain.Mensagem;
import com.ipora.api.domain.Solicitacao;
import com.ipora.api.dto.SolicitacaoResumoDTO;
import com.ipora.api.repository.CidadaoRepository;
import com.ipora.api.repository.LeituraMensagemRepository;
import com.ipora.api.repository.MensagemRepository;
import com.ipora.api.repository.SolicitacaoRepository;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/solicitacoes")
@Validated
public class SolicitacaoController {

    private static final Logger logger = LoggerFactory.getLogger(SolicitacaoController.class);

    // Limite de tamanho (10MB) já configurado também em application.properties.
    private static final long TAMANHO_MAXIMO_IMAGEM = 10L * 1024 * 1024;

    private static final java.util.Set<String> EXTENSOES_PERMITIDAS =
            java.util.Set.of("jpg", "jpeg", "png", "webp");

    @Autowired
    private SolicitacaoRepository solicitacaoRepository;

    @Autowired
    private CidadaoRepository cidadaoRepository;

    @Value("${aws.s3.bucket}")
    private String bucketName;

    @Value("${aws.region}")
    private String region;

    @Autowired
    private S3Client s3Client;

    @Autowired
    private com.ipora.api.service.ExpoNotificationService expoNotificationService;

    @Autowired
    private com.ipora.api.repository.MensagemRepository mensagemRepository;

    @Autowired
    private com.ipora.api.repository.ConfiguracaoRepository configuracaoRepository;

    @Autowired
    private LeituraMensagemRepository leituraRepository;


    /**
     * IDOR: define quem pode ler/escrever numa solicitacao especifica.
     * Libera para SUPER_ADMIN (acesso total), para o dono da solicitacao
     * (o proprio cidadao) e para a equipe da mesma cidade da solicitacao.
     */
    private boolean podeAcessarSolicitacao(Solicitacao s) {
        if (s == null) {
            return false;
        }
        if ("SUPER_ADMIN".equals(UsuarioAtual.perfil())) {
            return true;
        }
        Cidadao dono = s.getCidadao();
        Long meuId = UsuarioAtual.id();
        if (meuId != null && dono != null && meuId.equals(dono.getId())) {
            return true;
        }
        return UsuarioAtual.isEquipe()
                && dono != null
                && UsuarioAtual.mesmaCidade(dono.getCidade(), UsuarioAtual.cidade());
    }

    /**
     * IDOR nas rotas de leitura: so o proprio usuario pode marcar mensagens como
     * lidas "para" o proprio id. SUPER_ADMIN pode marcar para qualquer um.
     */
    private boolean podeMarcarLidoPara(Long usuarioId) {
        if (usuarioId == null) {
            return false;
        }
        if ("SUPER_ADMIN".equals(UsuarioAtual.perfil())) {
            return true;
        }
        Long meuId = UsuarioAtual.id();
        return meuId != null && meuId.equals(usuarioId);
    }

    private double calcularDistancia(double lat1, double lon1, double lat2, double lon2) {
        final int RAIO_TERRA = 6371; // Raio da Terra em Km

        double latDistance = Math.toRadians(lat2 - lat1);
        double lonDistance = Math.toRadians(lon2 - lon1);

        double a = Math.sin(latDistance / 2) * Math.sin(latDistance / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(lonDistance / 2) * Math.sin(lonDistance / 2);

        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));

        return RAIO_TERRA * c; // Retorna a distância em Quilômetros
    }

    /**
     * Valida o arquivo enviado no upload. Retorna null quando está tudo certo
     * ou uma mensagem de erro clara para devolver em 400 Bad Request.
     */
    private String validarImagem(MultipartFile imagem) {
        if (imagem == null || imagem.isEmpty()) {
            return "Imagem obrigatória.";
        }
        if (imagem.getSize() > TAMANHO_MAXIMO_IMAGEM) {
            return "Imagem excede o tamanho máximo de 10MB.";
        }
        String nomeOriginal = imagem.getOriginalFilename();
        if (nomeOriginal == null || nomeOriginal.isBlank()) {
            return "Nome do arquivo inválido.";
        }
        String extensao = extrairExtensao(nomeOriginal);
        if (!EXTENSOES_PERMITIDAS.contains(extensao)) {
            return "Formato não permitido. Use .jpg, .jpeg, .png ou .webp.";
        }
        String contentType = imagem.getContentType();
        if (contentType == null || !contentType.toLowerCase(java.util.Locale.ROOT).startsWith("image/")) {
            return "Tipo de arquivo inválido. Envie uma imagem.";
        }
        return null;
    }

    private String extrairExtensao(String nomeArquivo) {
        int ponto = nomeArquivo.lastIndexOf('.');
        if (ponto < 0 || ponto == nomeArquivo.length() - 1) {
            return "";
        }
        return nomeArquivo.substring(ponto + 1).toLowerCase(java.util.Locale.ROOT);
    }

    /** Remove caminhos/barreiras do nome original, mantendo apenas o nome do arquivo. */
    private String sanitizarNomeArquivo(String nomeOriginal) {
        if (nomeOriginal == null || nomeOriginal.isBlank()) {
            return "arquivo";
        }
        String nome = nomeOriginal.replace('\\', '/');
        int idx = nome.lastIndexOf('/');
        if (idx >= 0) {
            nome = nome.substring(idx + 1);
        }
        return nome;
    }

    @PostMapping(value = "/nova/{cidadaoId}", consumes = {"multipart/form-data"})
    public ResponseEntity<?> criarSolicitacao(
            @PathVariable Long cidadaoId,
            @NotBlank(message = "Categoria e obrigatoria.") @RequestParam("categoria") String categoria,
            @NotBlank(message = "Localizacao e obrigatoria.") @RequestParam("localizacao") String localizacao,
            @RequestParam(value = "latitude", required = false) Double latitude,
            @RequestParam(value = "longitude", required = false) Double longitude,
            @RequestParam(value = "observacao", required = false) String observacao,
            @RequestParam("imagem") MultipartFile imagem) {

        try {
            var cidadaoOpt = cidadaoRepository.findById(cidadaoId);
            if(cidadaoOpt.isEmpty()) {
                return ResponseEntity.badRequest().body("Cidadão não encontrado.");
            }

            com.ipora.api.domain.Cidadao cidadao = cidadaoOpt.get();
            String nomeCidade = cidadao.getCidade();

            // VALIDAÇÃO DO UPLOAD ANTES DE QUALQUER PROCESSAMENTO
            String erroImagem = validarImagem(imagem);
            if (erroImagem != null) {
                return ResponseEntity.badRequest().body(erroImagem);
            }

            // LÓGICA DE GEOFENCING (Cerca Virtual)
            // LÓGICA DE GEOFENCING DINÂMICO (Cerca Virtual via Banco)
            if (latitude != null && longitude != null) {
                var configOpt = configuracaoRepository.findByCidade(nomeCidade);

                if(configOpt.isPresent()) {
                    var config = configOpt.get();

                    // Fallbacks de segurança caso o Admin tenha deixado vazio
                    double centroLat = config.getLatitudeCentro() != null ? config.getLatitudeCentro() : -26.9877;
                    double centroLon = config.getLongitudeCentro() != null ? config.getLongitudeCentro() : -53.5350;
                    double raioPermitido = config.getRaioAtendimentoKm() != null ? config.getRaioAtendimentoKm() : 25.0;

                    double distancia = calcularDistancia(latitude, longitude, centroLat, centroLon);

                    // Se a pessoa estiver fora do raio permitido
                    if (distancia > raioPermitido) {
                        // Detalhes ficam APENAS no log do servidor. Nunca devolver
                        // GPS/centro/raio para o cliente (vazava a config da cidade).
                        logger.warn(
                                "Geofencing recusou solicitação: cidadaoId={}, gps=({}, {}), centro=({}, {}), distancia={}km, raio={}km",
                                cidadaoId, latitude, longitude, centroLat, centroLon, distancia, raioPermitido);
                        return ResponseEntity.status(403).body("Solicitação fora da área de atendimento da cidade.");
                    }
                }
            }

            String pastaCidade = nomeCidade.toLowerCase()
                    .replace(" ", "-")
                    .replaceAll("[ãáâàä]", "a")
                    .replaceAll("[éêèë]", "e")
                    .replaceAll("[íîìï]", "i")
                    .replaceAll("[óôòöõ]", "o")
                    .replaceAll("[úûùü]", "u")
                    .replaceAll("[ç]", "c");

            // 2. Cria o caminho completo: pasta-da-cidade/solicitacoes/nomedaarquivo.jpg
            String nomeArquivo = pastaCidade + "/solicitacoes/" + UUID.randomUUID().toString() + "_" + sanitizarNomeArquivo(imagem.getOriginalFilename());
            // UPLOAD DA IMAGEM PARA A AWS S3
            s3Client.putObject(PutObjectRequest.builder()
                            .bucket(bucketName)
                            .key(nomeArquivo)
                            .contentType(imagem.getContentType())
                            .build(),
                    software.amazon.awssdk.core.sync.RequestBody.fromBytes(imagem.getBytes()));

            String urlNuvem = String.format("https://%s.s3.%s.amazonaws.com/%s", bucketName, region, nomeArquivo);

            // SALVAR OS DADOS NO BANCO DE DADOS
            Solicitacao novaSolicitacao = new Solicitacao();
            novaSolicitacao.setCategoria(categoria);
            novaSolicitacao.setLocalizacao(localizacao);
            novaSolicitacao.setLatitude(latitude);
            novaSolicitacao.setLongitude(longitude);
            novaSolicitacao.setObservacao(observacao);
            novaSolicitacao.setStatus("PENDENTE");
            novaSolicitacao.setUrlImagem(urlNuvem);
            novaSolicitacao.setCidadao(cidadao);

            // GERAÇÃO INTELIGENTE DO PROTOCOLO
            String sigla = nomeCidade.length() >= 3
                    ? nomeCidade.substring(0, 3).toUpperCase().replace(" ", "")
                    : nomeCidade.toUpperCase();

            int anoAtual = java.time.LocalDate.now().getYear();
            java.time.LocalDateTime inicioAno = java.time.LocalDateTime.of(anoAtual, 1, 1, 0, 0);
            java.time.LocalDateTime fimAno = java.time.LocalDateTime.of(anoAtual, 12, 31, 23, 59, 59);

            Long contagem = solicitacaoRepository.countByCidadaoCidadeAndDataCriacaoBetween(nomeCidade, inicioAno, fimAno);
            String protocoloGerado = String.format("%s-%d-%04d", sigla, anoAtual, contagem + 1);

            novaSolicitacao.setProtocolo(protocoloGerado);

            Solicitacao solicitacaoSalva = solicitacaoRepository.save(novaSolicitacao);

            if (solicitacaoSalva.getCidadao() != null && solicitacaoSalva.getCategoria() != null) {
                List<com.ipora.api.domain.Cidadao> equipeSetor = cidadaoRepository.findByCidadeAndSetorAtuacaoContainingAndPerfilIn(
                        solicitacaoSalva.getCidadao().getCidade(),
                        solicitacaoSalva.getCategoria(),
                        java.util.Arrays.asList("GESTOR_SETOR", "FUNCIONARIO")
                );

                List<String> tokens = equipeSetor.stream()
                        .map(com.ipora.api.domain.Cidadao::getPushToken)
                        .collect(java.util.stream.Collectors.toList());

                expoNotificationService.enviarNotificacao(
                        tokens,
                        "Nova Solicitação: " + solicitacaoSalva.getCategoria(),
                        "Um novo problema foi relatado e aguarda análise."
                );
            }

            return ResponseEntity.ok(solicitacaoSalva);

        } catch (Exception e) {
            logger.error("Erro ao criar solicitação para cidadaoId={}", cidadaoId, e);
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/cidadao/{cidadaoId}")
    public ResponseEntity<List<SolicitacaoResumoDTO>> listarPorCidadao(@PathVariable Long cidadaoId) {
        // IDOR: sem esta conferenca, bastava trocar o id na URL para ler os
        // chamados (com fotos e dados pessoais) de qualquer cidadao. A equipe
        // mantem acesso porque o painel precisa consultar por cidade, mas o
        // cidadao comum so enxerga os proprios chamados.
        if (!UsuarioAtual.podeAcessarRegistroDe(cidadaoId)) {
            return ResponseEntity.status(403).build();
        }
        List<SolicitacaoResumoDTO> resumo = solicitacaoRepository.findByCidadaoIdOrderByDataCriacaoDesc(cidadaoId)
                .stream()
                .map(SolicitacaoResumoDTO::new)
                .toList();
        return ResponseEntity.ok(resumo);
    }

    /**
     * Espelha a RESPOSTA OFICIAL no chat, para incentivar a conversa no app.
     *
     * Regras que evitam spam e aviso duplo:
     *  - so espelha quando o texto realmente mudou (o PUT roda a cada "Salvar");
     *  - nao repete se a ultima mensagem da prefeitura for o mesmo texto;
     *  - nao dispara push proprio: o PUT ja avisa o cidadao da atualizacao.
     *
     * Fica no backend de proposito: o painel e o app gravam `resposta` em
     * endpoints diferentes, e os dois precisam espelhar.
     */
    private void espelharRespostaNoChat(Solicitacao solicitacao, String respostaAnterior) {
        String texto = solicitacao.getResposta();
        if (texto == null || texto.isBlank()) {
            return;
        }
        if (texto.trim().equals(respostaAnterior == null ? "" : respostaAnterior.trim())) {
            return;
        }

        Optional<Mensagem> ultima = mensagemRepository.findTopBySolicitacaoIdOrderByIdDesc(solicitacao.getId());
        if (ultima.isPresent()) {
            Mensagem anterior = ultima.get();
            if ("PREFEITURA".equals(anterior.getRemetente())
                    && texto.trim().equals(anterior.getTexto() == null ? "" : anterior.getTexto().trim())) {
                return;
            }
        }

        Mensagem nova = new Mensagem();
        nova.setTexto(texto);
        nova.setRemetente("PREFEITURA");
        nova.setSolicitacao(solicitacao);
        mensagemRepository.save(nova);
    }

    // =========================================================================
    // RELATORIOS (painel) - PDF gerado no navegador do gestor
    // =========================================================================
    // Teto de linhas por resposta. O filtro de periodo vem antes na tela, mas
    // o limite existe para ninguem conseguir derrubar a API pedindo "tudo".
    private static final int LIMITE_RELATORIO = 500;
    private static final int DIAS_MAXIMO_RELATORIO = 365;
    private static final int DIAS_MAXIMO_COM_IMAGENS = 30;
    private static final int LIMITE_COM_IMAGENS = 50;

    private final java.util.concurrent.ConcurrentHashMap<Long, Long> ultimaGeracaoRelatorio = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long INTERVALO_MINIMO_MS = 30_000; // 30 segundos

    private record EscopoRelatorio(String cidade, String setor) {
    }

    /**
     * Define o escopo do relatorio a partir do TOKEN, nunca da query.
     * A cidade vem do cidadao logado e o gestor de setor fica preso ao
     * proprio setor, mesmo que tente pedir outro. O setor volta sempre como
     * string, vazia quando nao ha filtro, porque e o que a query espera.
     */
    private EscopoRelatorio escopoRelatorio(String setorPedido) {
        String perfil = UsuarioAtual.perfil();

        String cidade = UsuarioAtual.cidade();
        if (cidade == null) {
            return null;
        }
        Long meuId = UsuarioAtual.id();

        String setor = setorPedido;
        if ("GESTOR_SETOR".equals(perfil)) {
            setor = meuId == null ? null : cidadaoRepository.findById(meuId)
                    .map(Cidadao::getSetorAtuacao)
                    .orElse(null);
        }
        if (setor == null || setor.isBlank()) {
            setor = "";
        }
        return new EscopoRelatorio(cidade, setor);
    }

    private record PeriodoRelatorio(java.time.LocalDateTime de, java.time.LocalDateTime ate) {
    }

    /**
     * Converte o intervalo do painel em datas. Sem `ate`, assume o fim do dia
     * da data pedida, senao o relatório do dia sairia vazio.
     */
    private PeriodoRelatorio periodoDe(@RequestParam String de, @RequestParam(required = false) String ate) {
        java.time.LocalDate inicio = java.time.LocalDate.parse(de);
        java.time.LocalDate fim = (ate == null || ate.isBlank())
                ? inicio
                : java.time.LocalDate.parse(ate);
        if (fim.isBefore(inicio)) {
            java.time.LocalDate troca = inicio;
            inicio = fim;
            fim = troca;
        }
        long dias = java.time.temporal.ChronoUnit.DAYS.between(inicio, fim);
        if (dias > DIAS_MAXIMO_RELATORIO) {
            throw new IllegalArgumentException("Periodo maximo permitido: " + DIAS_MAXIMO_RELATORIO + " dias.");
        }
        return new PeriodoRelatorio(
                inicio.atStartOfDay(),
                fim.atTime(java.time.LocalTime.MAX));
    }

    private ResponseEntity<?> semEscopo() {
        return ResponseEntity.status(403).body("Usuario sem cidade definida.");
    }

    private boolean podeGerarRelatorio() {
        Long usuarioId = UsuarioAtual.id();
        if (usuarioId == null) return false;
        long agora = System.currentTimeMillis();
        Long ultimo = ultimaGeracaoRelatorio.get(usuarioId);
        if (ultimo != null && agora - ultimo < INTERVALO_MINIMO_MS) {
            return false;
        }
        ultimaGeracaoRelatorio.put(usuarioId, agora);
        return true;
    }

    @PreAuthorize(Perfis.RELATORIO)
    @GetMapping("/relatorio/lista")
    public ResponseEntity<?> relatorioLista(
            @RequestParam String de,
            @RequestParam(required = false) String ate,
            @RequestParam(required = false) String setor,
            @RequestParam(required = false) String status,
            @RequestParam(required = false, defaultValue = "false") boolean incluirImagens) {

        if (!podeGerarRelatorio()) {
            return ResponseEntity.status(429).body("Aguarde 30 segundos para gerar outro relatorio.");
        }

        EscopoRelatorio escopo = escopoRelatorio(setor);
        if (escopo == null) return semEscopo();

        PeriodoRelatorio periodo = periodoDe(de, ate);

        if (incluirImagens) {
            long dias = java.time.temporal.ChronoUnit.DAYS.between(periodo.de().toLocalDate(), periodo.ate().toLocalDate());
            if (dias > DIAS_MAXIMO_COM_IMAGENS) {
                return ResponseEntity.badRequest().body("Para relatorio com imagens, o periodo maximo e " + DIAS_MAXIMO_COM_IMAGENS + " dias.");
            }
        }

        String statusFiltro = (status == null || status.isBlank()) ? "" : status;

        int limite = incluirImagens ? LIMITE_COM_IMAGENS : LIMITE_RELATORIO;
        List<Solicitacao> lista = solicitacaoRepository.relatorioLista(
                escopo.cidade(), escopo.setor(), statusFiltro,
                periodo.de(), periodo.ate(),
                org.springframework.data.domain.PageRequest.of(0, limite));

        long totalNoPeriodo = solicitacaoRepository.relatorioContagemPeriodo(
                escopo.cidade(), escopo.setor(), periodo.de(), periodo.ate());

        return ResponseEntity.ok(java.util.Map.of(
                "itens", lista,
                "totalNoPeriodo", totalNoPeriodo,
                "limite", limite,
                "truncado", totalNoPeriodo > lista.size(),
                "cidade", escopo.cidade(),
                "setorAplicado", escopo.setor(),
                "incluirImagens", incluirImagens));
    }

    @PreAuthorize(Perfis.RELATORIO)
    @GetMapping("/relatorio/metricas")
    public ResponseEntity<?> relatorioMetricas(
            @RequestParam String de,
            @RequestParam(required = false) String ate,
            @RequestParam(required = false) String setor) {

        if (!podeGerarRelatorio()) {
            return ResponseEntity.status(429).body("Aguarde 30 segundos para gerar outro relatorio.");
        }

        EscopoRelatorio escopo = escopoRelatorio(setor);
        if (escopo == null) return semEscopo();

        PeriodoRelatorio periodo = periodoDe(de, ate);

        long total = solicitacaoRepository.relatorioContagemPeriodo(
                escopo.cidade(), escopo.setor(), periodo.de(), periodo.ate());
        long pendentes = solicitacaoRepository.relatorioContagemPorStatus(
                escopo.cidade(), escopo.setor(), "PENDENTE", periodo.de(), periodo.ate());
        long emAndamento = solicitacaoRepository.relatorioContagemPorStatus(
                escopo.cidade(), escopo.setor(), "EM_ANDAMENTO", periodo.de(), periodo.ate());
        long resolvidas = solicitacaoRepository.relatorioContagemPorStatus(
                escopo.cidade(), escopo.setor(), "RESOLVIDO", periodo.de(), periodo.ate());

        return ResponseEntity.ok(java.util.Map.of(
                "cidade", escopo.cidade(),
                "setor", escopo.setor(),
                "de", periodo.de().toLocalDate().toString(),
                "ate", periodo.ate().toLocalDate().toString(),
                "total", total,
                "pendentes", pendentes,
                "emAndamento", emAndamento,
                "resolvidas", resolvidas));
    }

    /**
     * Mesmas metricas gerais do `/relatorio/metricas`, acrescidas do
     * detalhamento por setor (tabela + grafico no PDF).
     *
     * A agregacao por setor e sempre da cidade inteira (o grafico compara os
     * setores entre si); o `setor` aplicado continua vindo do escopo do token
     * para o resumo geral, exatamente como no endpoint anterior.
     */
    @PreAuthorize(Perfis.RELATORIO)
    @GetMapping("/relatorio/metricas/por-setor")
    public ResponseEntity<?> relatorioMetricasPorSetor(
            @RequestParam String de,
            @RequestParam(required = false) String ate,
            @RequestParam(required = false) String setor) {

        if (!podeGerarRelatorio()) {
            return ResponseEntity.status(429).body("Aguarde 30 segundos para gerar outro relatorio.");
        }

        EscopoRelatorio escopo = escopoRelatorio(setor);
        if (escopo == null) return semEscopo();

        PeriodoRelatorio periodo = periodoDe(de, ate);

        long total = solicitacaoRepository.relatorioContagemPeriodo(
                escopo.cidade(), escopo.setor(), periodo.de(), periodo.ate());
        long pendentes = solicitacaoRepository.relatorioContagemPorStatus(
                escopo.cidade(), escopo.setor(), "PENDENTE", periodo.de(), periodo.ate());
        long emAndamento = solicitacaoRepository.relatorioContagemPorStatus(
                escopo.cidade(), escopo.setor(), "EM_ANDAMENTO", periodo.de(), periodo.ate());
        long resolvidas = solicitacaoRepository.relatorioContagemPorStatus(
                escopo.cidade(), escopo.setor(), "RESOLVIDO", periodo.de(), periodo.ate());

        List<Object[]> raw = solicitacaoRepository.metricasPorSetor(
                escopo.cidade(), periodo.de(), periodo.ate());

        List<MetricaSetorDTO> porSetor = raw.stream()
                .map(r -> new MetricaSetorDTO(
                        (String) r[0],
                        ((Number) r[1]).longValue(),
                        ((Number) r[2]).longValue(),
                        ((Number) r[3]).longValue(),
                        ((Number) r[4]).longValue()
                ))
                .toList();

        return ResponseEntity.ok(java.util.Map.of(
                "cidade", escopo.cidade(),
                "setor", escopo.setor(),
                "de", periodo.de().toLocalDate().toString(),
                "ate", periodo.ate().toLocalDate().toString(),
                "total", total,
                "pendentes", pendentes,
                "emAndamento", emAndamento,
                "resolvidas", resolvidas,
                "porSetor", porSetor));
    }

    /**
     * Entrega os bytes da foto da solicitacao vindos do S3.
     *
     * Existe para o PDF: o navegador so consegue converter imagem em bytes
     * para embutir no PDF se a origem permitir CORS, e nao da para assumir
     * que o bucket tem. Servindo pelo backend, que ja tem credencial, o
     * painel le a imagem sem depender da configuracao do bucket.
     */
    @PreAuthorize(Perfis.RELATORIO)
    @GetMapping("/{id}/imagem-original")
    public ResponseEntity<byte[]> imagemOriginal(@PathVariable Long id) {
        logger.info("[imagem-original] Solicitacao id={}, usuarioId={}, usuarioPerfil={}", id, UsuarioAtual.id(), UsuarioAtual.perfil());
        logger.info("[imagem-original] Cidade do token: {}", UsuarioAtual.cidade());

        var opt = solicitacaoRepository.findById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();

        // Sem esta checagem, qualquer autenticado poderia percorrer os IDs e
        // baixar as fotos de outras cidades.
        String cidadeDoChamado = opt.get().getCidadao() == null
                ? null
                : opt.get().getCidadao().getCidade();
        String minhaCidade = UsuarioAtual.cidade();
        logger.info("[imagem-original] Cidade do chamado: {}, Cidade do usuario: {}", cidadeDoChamado, minhaCidade);
        if (minhaCidade == null || !UsuarioAtual.mesmaCidade(cidadeDoChamado, minhaCidade)) {
            logger.warn("[imagem-original] 403 - Cidade do chamado ({}) diverge da cidade do usuario ({})", cidadeDoChamado, minhaCidade);
            return ResponseEntity.status(403).build();
        }

        String url = opt.get().getUrlImagem();
        if (url == null || url.isBlank()) {
            logger.warn("[imagem-original] 404 - urlImagem eh nula ou vazia para solicitacao id={}", id);
            return ResponseEntity.notFound().build();
        }

        try {
            // Espera uma URL publica do proprio bucket, no formato que o upload gera.
            String chave = url.contains(".s3.") ? url.substring(url.indexOf(".com/") + 5) : url;
            var resposta = s3Client.getObjectAsBytes(
                    software.amazon.awssdk.services.s3.model.GetObjectRequest.builder()
                            .bucket(bucketName)
                            .key(chave)
                            .build());

            String contentType = resposta.response().contentType();
            if (contentType == null || contentType.isBlank()) {
                contentType = "image/jpeg";
            }
            return ResponseEntity.ok()
                    .contentType(org.springframework.http.MediaType.parseMediaType(contentType))
                    .body(resposta.asByteArray());
        } catch (Exception e) {
            logger.error("[imagem-original] Erro ao buscar imagem no S3 para solicitacao id={}: {}", id, e.getMessage(), e);
            // Falha aqui nao pode derrubar a tela: o PDF sai sem a foto.
            return ResponseEntity.noContent().build();
        }
    }

    /**
     * Entrega os bytes da foto de resolucao vindos do S3.
     *
     * Mesmo fluxo de `/imagem-original`: o painel le a foto da resolucao via
     * backend (que tem credencial e evita o problema de CORS do bucket) para
     * embutir no PDF do protocolo.
     */
    @PreAuthorize(Perfis.RELATORIO)
    @GetMapping("/{id}/imagem-resolucao")
    public ResponseEntity<byte[]> imagemResolucao(@PathVariable Long id) {
        logger.info("[imagem-resolucao] Solicitacao id={}, usuarioId={}, usuarioPerfil={}", id, UsuarioAtual.id(), UsuarioAtual.perfil());
        logger.info("[imagem-resolucao] Cidade do token: {}", UsuarioAtual.cidade());

        var opt = solicitacaoRepository.findById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();

        // Sem esta checagem, qualquer autenticado poderia percorrer os IDs e
        // baixar as fotos de outras cidades.
        String cidadeDoChamado = opt.get().getCidadao() == null
                ? null
                : opt.get().getCidadao().getCidade();
        String minhaCidade = UsuarioAtual.cidade();
        logger.info("[imagem-resolucao] Cidade do chamado: {}, Cidade do usuario: {}", cidadeDoChamado, minhaCidade);
        if (minhaCidade == null || !UsuarioAtual.mesmaCidade(cidadeDoChamado, minhaCidade)) {
            logger.warn("[imagem-resolucao] 403 - Cidade do chamado ({}) diverge da cidade do usuario ({})", cidadeDoChamado, minhaCidade);
            return ResponseEntity.status(403).build();
        }

        String url = opt.get().getUrlImagemResolvida();
        if (url == null || url.isBlank()) {
            logger.warn("[imagem-resolucao] 404 - urlImagem eh nula ou vazia para solicitacao id={}", id);
            return ResponseEntity.notFound().build();
        }

        try {
            // Espera uma URL publica do proprio bucket, no formato que o upload gera.
            String chave = url.contains(".s3.") ? url.substring(url.indexOf(".com/") + 5) : url;
            var resposta = s3Client.getObjectAsBytes(
                    software.amazon.awssdk.services.s3.model.GetObjectRequest.builder()
                            .bucket(bucketName)
                            .key(chave)
                            .build());

            String contentType = resposta.response().contentType();
            if (contentType == null || contentType.isBlank()) {
                contentType = "image/jpeg";
            }
            return ResponseEntity.ok()
                    .contentType(org.springframework.http.MediaType.parseMediaType(contentType))
                    .body(resposta.asByteArray());
        } catch (Exception e) {
            logger.error("[imagem-resolucao] Erro ao buscar imagem no S3 para solicitacao id={}: {}", id, e.getMessage(), e);
            // Falha aqui nao pode derrubar a tela: o PDF sai sem a foto.
            return ResponseEntity.noContent().build();
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<Solicitacao> atualizarSolicitacao(@PathVariable Long id, @RequestBody Solicitacao dados) {
        var opt = solicitacaoRepository.findById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();
        Solicitacao s = opt.get();

        // IDOR: bloqueia alteracao de chamado de outra cidade / outro dono.
        if (!podeAcessarSolicitacao(s)) {
            return ResponseEntity.status(403).build();
        }

        String respostaAnterior = s.getResposta();
        if (dados.getStatus() != null) s.setStatus(dados.getStatus());
        if (dados.getResposta() != null) s.setResposta(dados.getResposta());

        Solicitacao solicitacaoSalva = solicitacaoRepository.save(s);
        espelharRespostaNoChat(solicitacaoSalva, respostaAnterior);

        if (solicitacaoSalva.getCidadao() != null && solicitacaoSalva.getCidadao().getPushToken() != null) {
            expoNotificationService.enviarNotificacao(
                    java.util.Collections.singletonList(solicitacaoSalva.getCidadao().getPushToken()),
                    "Atualização no seu chamado!",
                    "Sua solicitação foi atualizada para: " + solicitacaoSalva.getStatus().replace("_", " ")
            );
        }

        return ResponseEntity.ok(solicitacaoSalva);
    }

    @PutMapping(value = "/{id}/atualizar-com-foto", consumes = {"multipart/form-data"})
    public ResponseEntity<?> atualizarComFoto(
            @PathVariable Long id,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "categoria", required = false) String categoria,
            @RequestParam(value = "resposta", required = false) String resposta,
            @RequestParam(value = "imagemResolvida", required = false) MultipartFile imagemResolvida) {

        try {
            var opt = solicitacaoRepository.findById(id);
            if (opt.isEmpty()) return ResponseEntity.notFound().build();
            Solicitacao s = opt.get();

            // IDOR: bloqueia alteracao de chamado de outra cidade / outro dono.
            if (!podeAcessarSolicitacao(s)) {
                return ResponseEntity.status(403).build();
            }

            String respostaAnterior = s.getResposta();

            if (status != null) s.setStatus(status);
            if (categoria != null) s.setCategoria(categoria);
            if (resposta != null) s.setResposta(resposta);

            if (imagemResolvida != null && !imagemResolvida.isEmpty()) {
                // VALIDAÇÃO DO UPLOAD ANTES DE GRAVAR NO S3
                String erroImagem = validarImagem(imagemResolvida);
                if (erroImagem != null) {
                    return ResponseEntity.badRequest().body(erroImagem);
                }

                // Recupera a cidade do dono da solicitação
                String nomeCidade = s.getCidadao().getCidade();

                String pastaCidade = nomeCidade.toLowerCase()
                        .replace(" ", "-")
                        .replaceAll("[ãáâàä]", "a")
                        .replaceAll("[éêèë]", "e")
                        .replaceAll("[íîìï]", "i")
                        .replaceAll("[óôòöõ]", "o")
                        .replaceAll("[úûùü]", "u")
                        .replaceAll("[ç]", "c");

                String nomeArquivo = pastaCidade + "/resolvidos/" + UUID.randomUUID().toString() + "_resolvido_" + sanitizarNomeArquivo(imagemResolvida.getOriginalFilename());

                s3Client.putObject(PutObjectRequest.builder()
                                .bucket(bucketName)
                                .key(nomeArquivo)
                                .contentType(imagemResolvida.getContentType())
                                .build(),
                        software.amazon.awssdk.core.sync.RequestBody.fromBytes(imagemResolvida.getBytes()));

                String urlNuvem = String.format("https://%s.s3.%s.amazonaws.com/%s", bucketName, region, nomeArquivo);
                s.setUrlImagemResolvida(urlNuvem);
            }

            Solicitacao solicitacaoSalva = solicitacaoRepository.save(s);
            espelharRespostaNoChat(solicitacaoSalva, respostaAnterior);

            if (solicitacaoSalva.getCidadao() != null && solicitacaoSalva.getCidadao().getPushToken() != null) {
                expoNotificationService.enviarNotificacao(
                        java.util.Collections.singletonList(solicitacaoSalva.getCidadao().getPushToken()),
                        "Atualização no seu chamado!",
                        "Sua solicitação foi atualizada para: " + solicitacaoSalva.getStatus().replace("_", " ")
                );
            }

            return ResponseEntity.ok(solicitacaoSalva);

        } catch (Exception e) {
            logger.error("Erro ao atualizar solicitação com foto para id={}", id, e);
            return ResponseEntity.internalServerError().build();
        }
    }

    // Chamados de terceiros. No app, so e chamado por reportos.tsx quando o
    // usuario e da equipe (isFuncionarioPrefeitura / isGestaoGlobal), entao o
    // cidadao nunca chega aqui. Travar nao afeta o app publicado.
    @PreAuthorize(Perfis.EQUIPE)
    @GetMapping("/cidade/{cidade}")
    public ResponseEntity<List<SolicitacaoResumoDTO>> listarPorCidade(@PathVariable String cidade) {
        List<SolicitacaoResumoDTO> resumo = solicitacaoRepository.findByCidadaoCidadeOrderByDataCriacaoDesc(cidade)
                .stream()
                .map(SolicitacaoResumoDTO::new)
                .toList();
        return ResponseEntity.ok(resumo);
    }

    @PreAuthorize(Perfis.EQUIPE)
    @GetMapping("/setor/{setor}")
    public ResponseEntity<java.util.List<Solicitacao>> listarPorSetorECidade(
            @PathVariable String setor,
            @RequestParam String cidade) {

        // Transforma o texto "Infraestrutura, Limpeza Urbana" numa lista separada: ["Infraestrutura", "Limpeza Urbana"]
        java.util.List<String> listaSetores = java.util.Arrays.stream(setor.split(","))
                .map(String::trim) // Remove espaços em branco que possam sobrar após a vírgula
                .collect(java.util.stream.Collectors.toList());

        // Usa o novo método do repositório que aceita listas (CategoriaIn)
        return ResponseEntity.ok(solicitacaoRepository.findByCategoriaInAndCidadaoCidadeOrderByDataCriacaoDesc(listaSetores, cidade));
    }

    @PreAuthorize(Perfis.EQUIPE)
    @GetMapping("/vereador")
    public ResponseEntity<List<Solicitacao>> listarParaVereador(@RequestParam String cidade) {
        List<String> statusPermitidos = java.util.Arrays.asList("EM_ANDAMENTO", "RESOLVIDO");
        return ResponseEntity.ok(solicitacaoRepository.findByCidadaoCidadeAndStatusInOrderByDataCriacaoDesc(cidade, statusPermitidos));
    }

    // No app so e chamado por carregarMetricas(), que exige Vereador ou Gestao Global.
    @PreAuthorize(Perfis.EQUIPE)
    @GetMapping("/metricas")
    public ResponseEntity<java.util.Map<String, Long>> obterMetricasParaApp(
            @RequestParam String cidade,
            @RequestParam(defaultValue = "TUDO") String periodo) {

        java.time.LocalDateTime dataFiltro = null;
        java.time.LocalDateTime agora = java.time.LocalDateTime.now();

        switch (periodo) {
            case "HOJE": dataFiltro = agora.with(java.time.LocalTime.MIN); break;
            case "SEMANA": dataFiltro = agora.minusDays(7); break;
            case "MES": dataFiltro = agora.minusDays(30); break;
            case "ANO": dataFiltro = agora.minusDays(365); break;
        }

        List<Solicitacao> lista;
        if (dataFiltro != null) {
            lista = solicitacaoRepository.findByCidadaoCidadeAndDataCriacaoAfterOrderByDataCriacaoDesc(cidade, dataFiltro);
        } else {
            lista = solicitacaoRepository.findByCidadaoCidadeOrderByDataCriacaoDesc(cidade);
        }

        java.util.Map<String, Long> metricas = new java.util.HashMap<>();
        java.time.LocalDateTime inicioHoje = agora.with(java.time.LocalTime.MIN);

        metricas.put("abertasHoje", lista.stream().filter(s -> s.getDataCriacao().isAfter(inicioHoje)).count());
        metricas.put("pendentes", lista.stream().filter(s -> "PENDENTE".equals(s.getStatus())).count());
        metricas.put("emAndamento", lista.stream().filter(s -> "EM_ANDAMENTO".equals(s.getStatus())).count());
        metricas.put("resolvidas", lista.stream().filter(s -> "RESOLVIDO".equals(s.getStatus())).count());
        metricas.put("total", (long) lista.size());

        return ResponseEntity.ok(metricas);
    }

    // Tela /lista-metricas. No app so e alcancavel via reportos.tsx -> abrirLista(),
    // que so existe se metricasData foi carregado, o que exige Vereador ou Gestao Global.
    @PreAuthorize(Perfis.EQUIPE)
    @GetMapping("/metricas/lista")
    public ResponseEntity<List<Solicitacao>> listarMetricasDetalhe(
            @RequestParam String cidade,
            @RequestParam String periodo,
            @RequestParam String tipo
    ) {
        java.time.LocalDateTime dataFiltro = null;
        java.time.LocalDateTime agora = java.time.LocalDateTime.now();

        switch (periodo) {
            case "HOJE": dataFiltro = agora.with(java.time.LocalTime.MIN); break;
            case "SEMANA": dataFiltro = agora.minusDays(7); break;
            case "MES": dataFiltro = agora.minusDays(30); break;
            case "ANO": dataFiltro = agora.minusDays(365); break;
        }

        List<Solicitacao> lista;
        if (dataFiltro != null) {
            lista = solicitacaoRepository.findByCidadaoCidadeAndDataCriacaoAfterOrderByDataCriacaoDesc(cidade, dataFiltro);
        } else {
            lista = solicitacaoRepository.findByCidadaoCidadeOrderByDataCriacaoDesc(cidade);
        }

        java.util.stream.Stream<Solicitacao> stream = lista.stream();

        if ("ABERTAS_HOJE".equals(tipo)) {
            java.time.LocalDateTime inicioHoje = agora.with(java.time.LocalTime.MIN);
            stream = stream.filter(s -> s.getDataCriacao().isAfter(inicioHoje));
        } else if (!"TOTAL".equals(tipo)) {
            stream = stream.filter(s -> s.getStatus().equals(tipo));
        }

        return ResponseEntity.ok(stream.collect(java.util.stream.Collectors.toList()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deletarSolicitacao(@PathVariable Long id) {

        // IDOR: sem esta conferencia, qualquer autenticado apagava chamados de
        // outra cidade / outro dono (e o historico de mensagens junto).
        var opt = solicitacaoRepository.findById(id);
        if (opt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        if (!podeAcessarSolicitacao(opt.get())) {
            return ResponseEntity.status(403).build();
        }

        // 1. Apaga primeiro as notificações da bolinha vermelha para destravar o banco
        var leituras = leituraRepository.findBySolicitacaoId(id);
        if (!leituras.isEmpty()) {
            leituraRepository.deleteAll(leituras);
        }

        // 2. Apaga o histórico de mensagens do chat
        var mensagens = mensagemRepository.findBySolicitacaoIdOrderByDataHoraAsc(id);
        if (!mensagens.isEmpty()) {
            mensagemRepository.deleteAll(mensagens);
        }

        // 3. após, apaga a solicitação
        solicitacaoRepository.deleteById(id);

        return ResponseEntity.noContent().build();
    }

    // SISTEMA DE CHAT

    // Puxa o histórico de um chamado
    @GetMapping("/{id}/mensagens")
    public ResponseEntity<List<com.ipora.api.domain.Mensagem>> listarMensagens(@PathVariable Long id) {
        var opt = solicitacaoRepository.findById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();

        // IDOR: sem esta conferencia, qualquer autenticado lia o chat de qualquer
        // chamado (com dados pessoais do cidadao) trocando o id na URL.
        if (!podeAcessarSolicitacao(opt.get())) {
            return ResponseEntity.status(403).build();
        }

        return ResponseEntity.ok(mensagemRepository.findBySolicitacaoIdOrderByDataHoraAsc(id));
    }

    // Envia uma nova mensagem (usado tanto pelo cidadão quanto pela prefeitura)
    @PostMapping("/{id}/mensagens")
    public ResponseEntity<com.ipora.api.domain.Mensagem> enviarMensagem(
            @PathVariable Long id,
            @RequestParam String texto,
            @RequestParam String remetente) {

        var opt = solicitacaoRepository.findById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();

        Solicitacao solicitacao = opt.get();

        // IDOR: so o dono do chamado, a equipe da mesma cidade ou o SUPER_ADMIN
        // podem escrever no chat da solicitacao.
        if (!podeAcessarSolicitacao(solicitacao)) {
            return ResponseEntity.status(403).build();
        }

        com.ipora.api.domain.Mensagem novaMensagem = new com.ipora.api.domain.Mensagem();
        novaMensagem.setTexto(texto);
        novaMensagem.setRemetente(remetente); // "CIDADÃO" ou "PREFEITURA"
        novaMensagem.setSolicitacao(solicitacao);

        com.ipora.api.domain.Mensagem salva = mensagemRepository.save(novaMensagem);

        //SISTEMA DE NOTIFICAÇÕES BIDIRECIONAL

        // Se a PREFEITURA enviou a mensagem, notifica o cidadão
        if (remetente.equals("PREFEITURA") && solicitacao.getCidadao() != null && solicitacao.getCidadao().getPushToken() != null) {
            expoNotificationService.enviarNotificacao(
                    java.util.Collections.singletonList(solicitacao.getCidadao().getPushToken()),
                    "Nova mensagem da sua solicitação!",
                    "Teve nova resposta no seu chamado de " + solicitacao.getCategoria()
            );
        }

        // Se o CIDADÃO enviou a mensagem, notifica os secretários do setor
        else if (remetente.equals("CIDADÃO") && solicitacao.getCidadao() != null) {

            // Vai ao banco e busca todos os GESTORES e FUNCIONÁRIOS da mesma cidade e que cuidam daquela categoria
            List<com.ipora.api.domain.Cidadao> equipeSetor = cidadaoRepository.findByCidadeAndSetorAtuacaoContainingAndPerfilIn(
                    solicitacao.getCidadao().getCidade(),
                    solicitacao.getCategoria(),
                    java.util.Arrays.asList("GESTOR_SETOR", "FUNCIONARIO")
            );

            // Pega apenas os "Push Tokens" que não são nulos
            List<String> tokensEquipe = equipeSetor.stream()
                    .map(com.ipora.api.domain.Cidadao::getPushToken)
                    .filter(token -> token != null && !token.isEmpty())
                    .collect(java.util.stream.Collectors.toList());

            if (!tokensEquipe.isEmpty()) {
                expoNotificationService.enviarNotificacao(
                        tokensEquipe,
                        "Nova mensagem de um Cidadão",
                        "O cidadão enviou uma mensagem no chamado: " + solicitacao.getProtocolo()
                );
            }
        }

        return ResponseEntity.ok(salva);
    }

    // SISTEMA DE LEITURA E NOTIFICAÇÕES VISUAIS NO APP

    @PostMapping("/{solicitacaoId}/marcar-lido/{usuarioId}")
    public ResponseEntity<Void> marcarComoLido(@PathVariable Long solicitacaoId, @PathVariable Long usuarioId) {
        // IDOR: sem esta conferencia, um cidadao trocava o usuarioId na URL e
        // limpava as notificacoes (ou gravava leitura) de outra pessoa.
        if (!podeMarcarLidoPara(usuarioId)) {
            return ResponseEntity.status(403).build();
        }

        // Pega a última mensagem (se o chat estiver vazio, assume o ID 0)
        Optional<Mensagem> ultimaMsg = mensagemRepository.findTopBySolicitacaoIdOrderByIdDesc(solicitacaoId);
        Long idDaUltima = ultimaMsg.map(Mensagem::getId).orElse(0L);

        Optional<LeituraMensagem> optLeitura = leituraRepository.findFirstByUsuarioIdAndSolicitacaoId(usuarioId, solicitacaoId);
        LeituraMensagem leitura;

        if (optLeitura.isPresent()) {
            leitura = optLeitura.get();
        } else {
            Cidadao cid = cidadaoRepository.findById(usuarioId).orElse(null);
            Solicitacao sol = solicitacaoRepository.findById(solicitacaoId).orElse(null);
            if (cid == null || sol == null) return ResponseEntity.badRequest().build();

            leitura = new LeituraMensagem(cid, sol, 0L);
        }

        // Agora ele salva a leitura SEMPRE, tirando o status de "NOVO" definitivamente
        leitura.setUltimaMensagemLidaId(idDaUltima);
        leituraRepository.save(leitura);

        return ResponseEntity.ok().build();
    }

    @PostMapping("/marcar-lido-lote/{usuarioId}")
    public ResponseEntity<Void> marcarVariosComoLido(@PathVariable Long usuarioId, @RequestBody List<Long> solicitacoesIds) {
        // IDOR: so o proprio usuario (ou SUPER_ADMIN) pode marcar leitura para si.
        if (!podeMarcarLidoPara(usuarioId)) {
            return ResponseEntity.status(403).build();
        }

        if (solicitacoesIds == null || solicitacoesIds.isEmpty()) return ResponseEntity.ok().build();

        Cidadao cid = cidadaoRepository.findById(usuarioId).orElse(null);
        if (cid == null) return ResponseEntity.badRequest().build();

        List<LeituraMensagem> leiturasParaSalvar = new ArrayList<>();

        for (Long solId : solicitacoesIds) {
            Solicitacao sol = solicitacaoRepository.findById(solId).orElse(null);
            if (sol == null) continue;

            Optional<Mensagem> ultimaMsg = mensagemRepository.findTopBySolicitacaoIdOrderByIdDesc(solId);
            Long idDaUltima = ultimaMsg.map(Mensagem::getId).orElse(0L);

            LeituraMensagem leitura = leituraRepository.findFirstByUsuarioIdAndSolicitacaoId(usuarioId, solId)
                    .orElse(new LeituraMensagem(cid, sol, 0L));

            leitura.setUltimaMensagemLidaId(idDaUltima);
            leiturasParaSalvar.add(leitura);
        }

        // Salva todos de uma vez só no PostgreSQL (Alta performance)
        leituraRepository.saveAll(leiturasParaSalvar);

        return ResponseEntity.ok().build();
    }

    // BUSCAR QUAIS CHAMADOS TÊM MENSAGENS NÃO LIDAS OU SÃO NOVOS
    @GetMapping("/nao-lidas/{usuarioId}")
    public ResponseEntity<java.util.Map<String, List<Long>>> buscarChamadosNaoLidos(@PathVariable Long usuarioId) {

        List<Long> chamadosNovos = new ArrayList<>();
        List<Long> chamadosComMensagem = new ArrayList<>();

        java.util.Map<String, List<Long>> resultado = new java.util.HashMap<>();

        // IDOR: o id vem da URL. Sem esta conferenca, um cidadao trocava o id
        // e lia o resumo de notificacoes de outra pessoa. O app e o painel
        // sempre chamam com o proprio id, entao o bloqueio nao os afeta.
        if (!UsuarioAtual.podeAcessarRegistroDe(usuarioId)) {
            return ResponseEntity.status(403).body(resultado);
        }

        Cidadao usuario = cidadaoRepository.findById(usuarioId).orElse(null);
        if (usuario == null) {
            resultado.put("novos", chamadosNovos);
            resultado.put("mensagens", chamadosComMensagem);
            return ResponseEntity.ok(resultado);
        }

        List<Solicitacao> chamadosParaVerificar;

        // Compara sobre o perfil normalizado: o banco grava "CIDADÃO" (com til),
        // e a comparacao crua com "CIDADAO" nunca era verdadeira, entao o cidadao
        // caia no ramo de setor e ficava sem nenhuma notificacao.
        String perfilUsuario = Perfis.normalizar(usuario.getPerfil());

        if (Perfis.PERFIL_CIDADAO.equals(perfilUsuario)) {
            chamadosParaVerificar = solicitacaoRepository.findByCidadaoIdOrderByDataCriacaoDesc(usuarioId);
        } else if ("SUPER_ADMIN".equals(perfilUsuario) || "PREFEITO".equals(perfilUsuario)) {
            chamadosParaVerificar = solicitacaoRepository.findByCidadaoCidadeOrderByDataCriacaoDesc(usuario.getCidade());
        } else {
            List<String> nomesSetores = new ArrayList<>();
            if (usuario.getSetorAtuacao() != null) {
                nomesSetores = java.util.Arrays.stream(usuario.getSetorAtuacao().split(","))
                        .map(String::trim).collect(java.util.stream.Collectors.toList());
            }
            chamadosParaVerificar = solicitacaoRepository.findByCategoriaInAndCidadaoCidadeOrderByDataCriacaoDesc(nomesSetores, usuario.getCidade());
        }

        for (Solicitacao sol : chamadosParaVerificar) {
            Optional<LeituraMensagem> leitura = leituraRepository.findFirstByUsuarioIdAndSolicitacaoId(usuarioId, sol.getId());

            // CASO 1: Nunca abriu o chamado (É NOVO para este utilizador)
            if (leitura.isEmpty()) {
                chamadosNovos.add(sol.getId());
                continue;
            }

            // CASO 2: Já abriu antes, mas tem mensagem nova desde a última leitura
            Optional<Mensagem> ultimaMsg = mensagemRepository.findTopBySolicitacaoIdOrderByIdDesc(sol.getId());
            if (ultimaMsg.isPresent()) {
                if (ultimaMsg.get().getId() > leitura.get().getUltimaMensagemLidaId()) {
                    chamadosComMensagem.add(sol.getId());
                }
            }
        }

        resultado.put("novos", chamadosNovos);
        resultado.put("mensagens", chamadosComMensagem);
        return ResponseEntity.ok(resultado);
    }
}