package com.ipora.api.config;

import com.ipora.api.domain.ConfiguracaoGlobal;
import com.ipora.api.repository.ConfiguracaoGlobalRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Bloqueia o uso do sistema enquanto a manutencao global estiver ativa.
 *
 * <p>Quando {@link ConfiguracaoGlobal#isEmManutencao()} e true, apenas:
 * <ul>
 *   <li>GET /api/configuracao-global/manutencao (tela de manutencao do app/painel);</li>
 *   <li>POST /api/cidadaos/login (o app precisa autenticar para mostrar o estado);</li>
 *   <li>requisicoes de usuarios com perfil SUPER_ADMIN (para poder desligar a manutencao).</li>
 * </ul>
 * passam adiante. Qualquer outra requisicao recebe 503.
 *
 * <p>Este filtro roda DEPOIS do {@link SecurityFilter} (ver SecurityConfig), entao o
 * token JWT ja foi validado e o {@link SecurityContextHolder} ja contem a autenticacao
 * (ou nao) quando chegamos aqui.
 */
public class ManutencaoFilter extends OncePerRequestFilter {

    private static final String ENDPOINT_MANUTENCAO = "/api/configuracao-global/manutencao";
    private static final String ENDPOINT_LOGIN = "/api/cidadaos/login";
    private static final String ENDPOINT_AUTH_LOGIN = "/api/auth/login";
    private static final String ENDPOINT_AUTH_REFRESH = "/api/auth/refresh";
    private static final String ENDPOINT_AUTH_LOGIN_OTP_SOLICITAR = "/api/auth/login-otp/solicitar";
    private static final String ENDPOINT_AUTH_LOGIN_OTP_VALIDAR = "/api/auth/login-otp/validar";
    private static final String ROLE_SUPER_ADMIN = "ROLE_SUPER_ADMIN";

    private final ConfiguracaoGlobalRepository configuracaoGlobalRepository;

    public ManutencaoFilter(ConfiguracaoGlobalRepository configuracaoGlobalRepository) {
        this.configuracaoGlobalRepository = configuracaoGlobalRepository;
    }

    /**
     * Preflight CORS (OPTIONS) nao e uma requisicao de negocio: deixa-lo passar evita
     * que o navegador nao consiga nem carregar a tela de manutencao durante o bloqueio.
     * Mesma estrategia do {@link SecurityFilter}.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return HttpMethod.OPTIONS.matches(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        ConfiguracaoGlobal config = configuracaoGlobalRepository.findAll().stream()
                .findFirst()
                .orElse(null);

        // Sem registro no banco, o sistema nao esta em manutencao.
        if (config == null || !config.isEmManutencao()) {
            filterChain.doFilter(request, response);
            return;
        }

        // Endpoints publicos que precisam continuar respondendo durante a manutencao.
        if (isManutencaoEndpoint(request) || isLoginEndpoint(request) || isAuthEndpoint(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        // SUPER_ADMIN segue acessando para conseguir desligar a manutencao.
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> ROLE_SUPER_ADMIN.equals(a.getAuthority()))) {
            filterChain.doFilter(request, response);
            return;
        }

        responderManutencao(response);
    }

    private boolean isManutencaoEndpoint(HttpServletRequest request) {
        return HttpMethod.GET.matches(request.getMethod())
                && ENDPOINT_MANUTENCAO.equals(request.getRequestURI());
    }

    private boolean isLoginEndpoint(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod())
                && ENDPOINT_LOGIN.equals(request.getRequestURI());
    }

    /**
     * O app novo e o painel usam o fluxo novo de autenticacao. Durante a
     * manutencao eles precisam continuar conseguindo entrar (mesmo tratamento do
     * login antigo) e renovar o access token para a sessao nao morrer.
     */
    private boolean isAuthEndpoint(HttpServletRequest request) {
        if (!HttpMethod.POST.matches(request.getMethod())) {
            return false;
        }
        String uri = request.getRequestURI();
        return ENDPOINT_AUTH_LOGIN.equals(uri) || ENDPOINT_AUTH_REFRESH.equals(uri)
                || ENDPOINT_AUTH_LOGIN_OTP_SOLICITAR.equals(uri)
                || ENDPOINT_AUTH_LOGIN_OTP_VALIDAR.equals(uri);
    }

    private void responderManutencao(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"mensagem\":\"O sistema está temporariamente em manutenção.\"}");
    }
}
