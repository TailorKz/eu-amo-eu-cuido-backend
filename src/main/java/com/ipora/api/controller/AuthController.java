package com.ipora.api.controller;

import com.ipora.api.config.Perfis;
import com.ipora.api.config.UsuarioAtual;
import com.ipora.api.domain.CanalNotificacao;
import com.ipora.api.domain.Cidadao;
import com.ipora.api.domain.CidadaoResponseDTO;
import com.ipora.api.domain.RefreshToken;
import com.ipora.api.dto.AuthLoginResponse;
import com.ipora.api.dto.CidadaoLoginRequest;
import com.ipora.api.dto.LoginOtpSolicitarRequest;
import com.ipora.api.dto.LoginOtpValidarRequest;
import com.ipora.api.dto.RefreshTokenRequest;
import com.ipora.api.repository.CidadaoRepository;
import com.ipora.api.service.OtpNotificacaoService;
import com.ipora.api.service.RefreshTokenService;
import com.ipora.api.service.TokenRevogadoService;
import com.ipora.api.service.TokenService;
import com.ipora.api.util.HashUtil;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fluxo de autenticacao novo, com refresh token rotation.
 *
 * <p>Convive com o fluxo antigo ({@code CidadaoController.login}, que segue
 * gerando JWT de 1 ano no corpo) para nao quebrar o app ja publicado nas lojas.
 * O app novo e o painel web passam a usar estes endpoints.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final String COOKIE_ACCESS_TOKEN = "access_token";
    private static final String COOKIE_REFRESH_TOKEN = "refresh_token";
    private static final String PREFIXO_BEARER = "Bearer ";

    private final CidadaoRepository cidadaoRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final RefreshTokenService refreshTokenService;
    private final TokenRevogadoService tokenRevogadoService;
    private final OtpNotificacaoService otpNotificacaoService;
    private final long accessExpiracaoMinutos;
    private final boolean cookiesSecure;
    private final String cookiesSameSite;

    // ------------------------------------------------------------------
    // Login sem senha (OTP) - estado em memoria
    // ------------------------------------------------------------------

    private static final int OTP_VALIDADE_MINUTOS = 10;

    // OTP de login guardado em memoria (chave telefone::cidade -> codigo + expiracao).
    private record OtpLogin(String codigo, LocalDateTime expiracao) {}

    private final Map<String, OtpLogin> cacheOtpLogin = new ConcurrentHashMap<>();
    private final Map<String, Bucket> cacheRateLimitLoginOtp = new ConcurrentHashMap<>();
    private final Map<String, Bucket> cacheRateLimitLoginOtpValidacao = new ConcurrentHashMap<>();
    private final Map<String, Bucket> cacheRateLimitValidarUsuarioPreOtp = new ConcurrentHashMap<>();

    // Perfis com acesso ao painel administrativo (comparados com Perfis.normalizar).
    private static final java.util.Set<String> PERFIS_PAINEL = java.util.Set.of(
            "FUNCIONARIO", "GESTOR_SETOR", "SUPER_ADMIN", "VEREADOR", "PREFEITO");

    public AuthController(
            CidadaoRepository cidadaoRepository,
            PasswordEncoder passwordEncoder,
            TokenService tokenService,
            RefreshTokenService refreshTokenService,
            TokenRevogadoService tokenRevogadoService,
            OtpNotificacaoService otpNotificacaoService,
            @Value("${api.security.token.access-expiracao-minutos:15}") long accessExpiracaoMinutos,
            @Value("${app.cookies.secure:true}") boolean cookiesSecure,
            @Value("${app.cookies.same-site:Strict}") String cookiesSameSite) {
        this.cidadaoRepository = cidadaoRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.refreshTokenService = refreshTokenService;
        this.tokenRevogadoService = tokenRevogadoService;
        this.otpNotificacaoService = otpNotificacaoService;
        this.accessExpiracaoMinutos = accessExpiracaoMinutos;
        this.cookiesSecure = cookiesSecure;
        this.cookiesSameSite = cookiesSameSite;
    }

    /**
     * Login do app novo e do painel web. Devolve os tokens no corpo (para o app)
     * e tambem em cookies HttpOnly (para o painel). O app antigo continua usando
     * {@code /api/cidadaos/login} sem nenhuma alteracao.
     */
    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody CidadaoLoginRequest dadosLogin,
            HttpServletResponse response) {

        var cidadaoOpt = cidadaoRepository.findByTelefoneAndCidade(
                dadosLogin.getTelefone(), dadosLogin.getCidade());
        if (cidadaoOpt.isEmpty()) {
            return ResponseEntity.status(401).body("Número de celular ou senha incorretos.");
        }

        Cidadao cidadao = cidadaoOpt.get();
        if (Boolean.TRUE.equals(cidadao.getBloqueado())) {
            return ResponseEntity.status(403).body("Usuário bloqueado pela administração.");
        }
        if (!passwordEncoder.matches(dadosLogin.getSenha(), cidadao.getSenha())) {
            return ResponseEntity.status(401).body("Número de celular ou senha incorretos.");
        }

        String accessToken = tokenService.gerarAccessToken(cidadao);
        String refreshToken = refreshTokenService.criar(cidadao);

        definirCookies(response, accessToken, refreshToken);

        AuthLoginResponse corpo = new AuthLoginResponse(
                accessToken,
                refreshToken,
                accessExpiracaoMinutos * 60,
                new CidadaoResponseDTO(cidadao));
        return ResponseEntity.ok(corpo);
    }

    // ------------------------------------------------------------------
    // Login sem senha (OTP)
    // ------------------------------------------------------------------

    private static String chaveOtp(String telefone, String cidade) {
        return telefone + "::" + (cidade == null ? "" : cidade);
    }

    private Bucket criarBucketLoginOtp() {
        // Mesmo limite do cadastro: 3 disparos por hora por telefone.
        Bandwidth limit = Bandwidth.classic(3, Refill.greedy(3, Duration.ofHours(1)));
        return Bucket.builder().addLimit(limit).build();
    }

    private Bucket criarBucketLoginOtpValidacao() {
        // Impede brute force no codigo: 5 tentativas a cada 15 minutos por telefone.
        Bandwidth limit = Bandwidth.classic(5, Refill.greedy(5, Duration.ofMinutes(15)));
        return Bucket.builder().addLimit(limit).build();
    }

    // Gerador criptograficamente seguro para o OTP. `java.util.Random` e
    // previsivel e permitia deduzir o codigo de login por brute force.
    private static final java.security.SecureRandom SECURE_RANDOM = new java.security.SecureRandom();

    private String gerarCodigoOtp() {
        return String.format("%04d", SECURE_RANDOM.nextInt(10000));
    }

    /**
     * Validacao previa, antes de enviar o OTP de login: confirma que o usuario
     * existe, nao esta bloqueado e tem perfil de painel. Nao envia nada.
     * Publico (sem autenticacao). Usa o mesmo limite do {@code /solicitar}.
     */
    @PostMapping("/login-otp/validar-usuario")
    public ResponseEntity<?> validarUsuarioPreOtp(@Valid @RequestBody LoginOtpSolicitarRequest corpo) {

        String telefone = corpo.getTelefone();
        String cidade = corpo.getCidade();

        // Rate limit: 3 por hora por telefone (mesma configuracao do /solicitar,
        // mas com bucket proprio para nao consumir as tentativas de envio do OTP).
        Bucket bucket = cacheRateLimitValidarUsuarioPreOtp.computeIfAbsent(telefone, k -> criarBucketLoginOtp());
        if (!bucket.tryConsume(1)) {
            return ResponseEntity.status(429).body("Muitas tentativas. Aguarde 1 hora para tentar de novo.");
        }

        var cidadaoOpt = cidadaoRepository.findByTelefoneAndCidade(telefone, cidade);
        if (cidadaoOpt.isEmpty()) {
            return ResponseEntity.status(404).body("Número não encontrado nesta cidade");
        }

        Cidadao cidadao = cidadaoOpt.get();
        if (Boolean.TRUE.equals(cidadao.getBloqueado())) {
            return ResponseEntity.status(403).body("Usuário bloqueado. Contate o administrador.");
        }

        String perfil = Perfis.normalizar(cidadao.getPerfil());
        if (!PERFIS_PAINEL.contains(perfil)) {
            return ResponseEntity.status(403).body("Este número não tem acesso ao painel administrativo.");
        }

        return ResponseEntity.ok().build();
    }

    /**
     * Solicita o envio do OTP para login sem senha. O codigo fica guardado em
     * memoria com expiracao de 10 minutos e NAO e devolvido no corpo da resposta.
     */
    @PostMapping("/login-otp/solicitar")
    public ResponseEntity<?> solicitarLoginOtp(@Valid @RequestBody LoginOtpSolicitarRequest corpo) {

        String telefone = corpo.getTelefone();
        String cidade = corpo.getCidade();

        // Rate limit: 3 disparos por hora por telefone (mesmo bucket do cadastro).
        Bucket bucket = cacheRateLimitLoginOtp.computeIfAbsent(telefone, k -> criarBucketLoginOtp());
        if (!bucket.tryConsume(1)) {
            return ResponseEntity.status(429).body("Muitas tentativas. Aguarde 1 hora para pedir outro código.");
        }

        var cidadaoOpt = cidadaoRepository.findByTelefoneAndCidade(telefone, cidade);
        if (cidadaoOpt.isEmpty()) {
            // Anti-enumeracao: responde como se tivesse enviado, mas nao envia nada.
            return ResponseEntity.ok().build();
        }

        Cidadao cidadao = cidadaoOpt.get();
        if (Boolean.TRUE.equals(cidadao.getBloqueado())) {
            return ResponseEntity.status(403).body("Usuário bloqueado pela administração.");
        }

        String codigo = gerarCodigoOtp();
        cacheOtpLogin.put(chaveOtp(telefone, cidade),
                new OtpLogin(codigo, LocalDateTime.now().plusMinutes(OTP_VALIDADE_MINUTOS)));

        otpNotificacaoService.enviarCodigo(cidadao.getTelefone(), codigo,
                CanalNotificacao.fromString(corpo.getCanal()));

        // SEGURANCA: o codigo nao volta no corpo. A validacao e feita no servidor.
        return ResponseEntity.ok().build();
    }

    /**
     * Valida o OTP e, se correto, gera access + refresh token respondendo
     * exatamente como o login normal. O OTP e de uso unico e removido aqui.
     */
    @PostMapping("/login-otp/validar")
    public ResponseEntity<?> validarLoginOtp(@Valid @RequestBody LoginOtpValidarRequest corpo,
            HttpServletResponse response) {

        String telefone = corpo.getTelefone();
        String cidade = corpo.getCidade();

        // Rate limit proprio para impedir brute force no codigo OTP.
        Bucket bucket = cacheRateLimitLoginOtpValidacao.computeIfAbsent(telefone, k -> criarBucketLoginOtpValidacao());
        if (!bucket.tryConsume(1)) {
            return ResponseEntity.status(429).body("Muitas tentativas. Aguarde 15 minutos para tentar de novo.");
        }

        String chave = chaveOtp(telefone, cidade);
        OtpLogin otp = cacheOtpLogin.get(chave);

        // Nenhum codigo solicitado (ou ja consumido) / expirado.
        if (otp == null || otp.expiracao().isBefore(LocalDateTime.now())) {
            cacheOtpLogin.remove(chave);
            return ResponseEntity.status(401).body("Código inválido ou expirado.");
        }

        // Nao bate com o codigo digitado.
        if (!otp.codigo().equals(corpo.getCodigo())) {
            return ResponseEntity.status(401).body("Código inválido ou expirado.");
        }

        // Codigo valido e de uso unico: remove imediatamente para nao ser reutilizado.
        cacheOtpLogin.remove(chave);

        var cidadaoOpt = cidadaoRepository.findByTelefoneAndCidade(telefone, cidade);
        if (cidadaoOpt.isEmpty()) {
            // Anti-enumeracao: mesma mensagem do codigo invalido.
            return ResponseEntity.status(401).body("Código inválido ou expirado.");
        }

        Cidadao cidadao = cidadaoOpt.get();
        if (Boolean.TRUE.equals(cidadao.getBloqueado())) {
            return ResponseEntity.status(403).body("Usuário bloqueado pela administração.");
        }

        String accessToken = tokenService.gerarAccessToken(cidadao);
        String refreshToken = refreshTokenService.criar(cidadao);

        definirCookies(response, accessToken, refreshToken);

        AuthLoginResponse corpoResposta = new AuthLoginResponse(
                accessToken,
                refreshToken,
                accessExpiracaoMinutos * 60,
                new CidadaoResponseDTO(cidadao));
        return ResponseEntity.ok(corpoResposta);
    }

    /**
     * Rotaciona o refresh token. Detecta reutilizacao: se o token ja foi usado,
     * revoga toda a familia do usuario e responde 401.
     */
    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@RequestBody(required = false) RefreshTokenRequest corpo,
            HttpServletRequest request,
            HttpServletResponse response) {

        String refreshToken = extrairRefreshToken(corpo, request);
        if (refreshToken == null || refreshToken.isBlank()) {
            return ResponseEntity.status(401).body("Refresh token ausente.");
        }

        Optional<RefreshToken> rtOpt = refreshTokenService.buscarValido(refreshToken);
        if (rtOpt.isEmpty()) {
            return ResponseEntity.status(401).body("Refresh token inválido ou expirado.");
        }

        RefreshToken rt = rtOpt.get();

        // REUTILIZACAO DETECTADA: o token ja foi rotacionado antes.
        if (rt.isUsado()) {
            refreshTokenService.revogarTodosDoUsuario(rt.getUsuarioId());
            return ResponseEntity.status(401).body("Refresh token reutilizado.");
        }

        var cidadaoOpt = cidadaoRepository.findById(rt.getUsuarioId());
        if (cidadaoOpt.isEmpty()) {
            return ResponseEntity.status(401).body("Usuário não encontrado.");
        }

        Cidadao cidadao = cidadaoOpt.get();
        if (Boolean.TRUE.equals(cidadao.getBloqueado())) {
            return ResponseEntity.status(403).body("Usuário bloqueado pela administração.");
        }

        String novoAccessToken = tokenService.gerarAccessToken(cidadao);
        String novoRefreshToken = refreshTokenService.criar(cidadao);

        // Marca o antigo como usado, apontando para o hash do novo.
        refreshTokenService.usar(rt, HashUtil.sha256(novoRefreshToken));

        definirCookies(response, novoAccessToken, novoRefreshToken);

        AuthLoginResponse novoCorpo = new AuthLoginResponse(
                novoAccessToken,
                novoRefreshToken,
                accessExpiracaoMinutos * 60,
                new CidadaoResponseDTO(cidadao));
        return ResponseEntity.ok(novoCorpo);
    }

    /**
     * Logout. Adiciona o access token (header ou cookie) a denylist e revoga o
     * refresh token (corpo ou cookie). Para o painel, que nao consegue ler o
     * refresh token HttpOnly, revoga todos os tokens do usuario autenticado.
     */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestBody(required = false) RefreshTokenRequest corpo,
            HttpServletRequest request,
            HttpServletResponse response) {

        String accessToken = extrairAccessToken(request);
        if (accessToken != null && !accessToken.isBlank()) {
            tokenRevogadoService.revogar(accessToken);
        }

        String refreshToken = extrairRefreshToken(corpo, request);
        if (refreshToken != null && !refreshToken.isBlank()) {
            refreshTokenService.revogar(HashUtil.sha256(refreshToken));
        } else {
            Long usuarioId = UsuarioAtual.id();
            if (usuarioId != null) {
                refreshTokenService.revogarTodosDoUsuario(usuarioId);
            }
        }

        limparCookies(response);
        return ResponseEntity.noContent().build();
    }

    /** Revoga todos os refresh tokens do usuario autenticado (ex.: troca de senha). */
    @PostMapping("/revogar-todos")
    public ResponseEntity<Void> revogarTodos() {
        Long usuarioId = UsuarioAtual.id();
        if (usuarioId == null) {
            return ResponseEntity.status(401).build();
        }
        refreshTokenService.revogarTodosDoUsuario(usuarioId);
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private String extrairAccessToken(HttpServletRequest request) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization != null && authorization.startsWith(PREFIXO_BEARER)) {
            String token = authorization.substring(PREFIXO_BEARER.length()).trim();
            if (!token.isBlank()) {
                return token;
            }
        }
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE_ACCESS_TOKEN.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    private String extrairRefreshToken(RefreshTokenRequest corpo, HttpServletRequest request) {
        if (corpo != null && corpo.getRefreshToken() != null && !corpo.getRefreshToken().isBlank()) {
            return corpo.getRefreshToken();
        }
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE_REFRESH_TOKEN.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    private void definirCookies(HttpServletResponse response, String accessToken, String refreshToken) {
        ResponseCookie accessCookie = ResponseCookie.from(COOKIE_ACCESS_TOKEN, accessToken)
                .httpOnly(true)
                .secure(cookiesSecure)
                .sameSite(cookiesSameSite)
                .path("/")
                .maxAge(Duration.ofMinutes(accessExpiracaoMinutos))
                .build();

        ResponseCookie refreshCookie = ResponseCookie.from(COOKIE_REFRESH_TOKEN, refreshToken)
                .httpOnly(true)
                .secure(cookiesSecure)
                .sameSite(cookiesSameSite)
                .path("/api/auth/refresh")
                .maxAge(Duration.ofDays(30))
                .build();

        response.addHeader(HttpHeaders.SET_COOKIE, accessCookie.toString());
        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie.toString());
    }

    private void limparCookies(HttpServletResponse response) {
        ResponseCookie accessCookie = ResponseCookie.from(COOKIE_ACCESS_TOKEN, "")
                .httpOnly(true)
                .secure(cookiesSecure)
                .sameSite(cookiesSameSite)
                .path("/")
                .maxAge(Duration.ZERO)
                .build();

        ResponseCookie refreshCookie = ResponseCookie.from(COOKIE_REFRESH_TOKEN, "")
                .httpOnly(true)
                .secure(cookiesSecure)
                .sameSite(cookiesSameSite)
                .path("/api/auth/refresh")
                .maxAge(Duration.ZERO)
                .build();

        response.addHeader(HttpHeaders.SET_COOKIE, accessCookie.toString());
        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie.toString());
    }
}
