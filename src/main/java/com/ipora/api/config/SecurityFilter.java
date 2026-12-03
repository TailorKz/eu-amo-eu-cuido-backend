package com.ipora.api.config;

import com.auth0.jwt.interfaces.DecodedJWT;
import com.ipora.api.domain.Cidadao;
import com.ipora.api.repository.CidadaoRepository;
import com.ipora.api.service.TokenRevogadoService;
import com.ipora.api.service.TokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class SecurityFilter extends OncePerRequestFilter {

    private static final String PREFIXO = "Bearer ";
    private static final String PERFIL_PADRAO = "CIDADAO";
    private static final String COOKIE_ACCESS_TOKEN = "access_token";

    private final TokenService tokenService;
    private final CidadaoRepository cidadaoRepository;
    private final TokenRevogadoService tokenRevogadoService;

    public SecurityFilter(TokenService tokenService, CidadaoRepository cidadaoRepository,
            TokenRevogadoService tokenRevogadoService) {
        this.tokenService = tokenService;
        this.cidadaoRepository = cidadaoRepository;
        this.tokenRevogadoService = tokenRevogadoService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if ("OPTIONS".equals(request.getMethod())) {
            return true;
        }
        // /api/auth/login e /api/auth/refresh sao publicos e fazem a propria
        // validacao. Se chegar um access token antigo/expirado (via header do app
        // ou cookie do painel), nao podemos deixar o filtro responder 401 antes
        // do controller: o refresh precisa rodar justamente para renovar um token
        // expirado, e o login precisa funcionar mesmo com cookie velho.
        if ("POST".equalsIgnoreCase(request.getMethod())) {
            String uri = request.getRequestURI();
            return "/api/auth/login".equals(uri) || "/api/auth/refresh".equals(uri)
                    || "/api/auth/login-otp/validar-usuario".equals(uri)
                    || "/api/auth/login-otp/solicitar".equals(uri)
                    || "/api/auth/login-otp/validar".equals(uri);
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        SecurityContextHolder.clearContext();

        Optional<String> token = recuperarToken(request);
        if (token.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }

        // Denylist: se o access token foi revogado (logout), bloqueia ate expirar.
        if (tokenRevogadoService.estaRevogado(token.get())) {
            responder(response, HttpStatus.UNAUTHORIZED, "Token revogado.");
            return;
        }

        Optional<DecodedJWT> jwt = tokenService.validar(token.get());
        if (jwt.isEmpty()) {
            responder(response, HttpStatus.UNAUTHORIZED, "Token JWT inválido ou expirado.");
            return;
        }

        Optional<Cidadao> cidadao = buscarCidadao(jwt.get());
        if (cidadao.isEmpty()) {
            responder(response, HttpStatus.UNAUTHORIZED, "Usuário do token não existe mais.");
            return;
        }

        if (Boolean.TRUE.equals(cidadao.get().getBloqueado())) {
            responder(response, HttpStatus.FORBIDDEN, "Usuário bloqueado pela administração.");
            return;
        }

        String perfil = cidadao.get().getPerfil();
        // O principal passa a ser o ID do usuario (antes era o telefone) para que os
        // controllers possam conferir propriedade do recurso, impedindo IDOR.
        // Nada no projeto consumia o telefone como principal, entao a troca e neutra.
        var authentication = new UsernamePasswordAuthenticationToken(
                cidadao.get().getId(),
                null,
                List.of(new SimpleGrantedAuthority(authorityDe(perfil))));
        // A cidade viaja no proprio token (gerado em TokenService.gerarToken), e e
        // mais confiavel do que confiar no registro do Cidadao estar alinhado. Fica
        // exposta via UsuarioAtual.cidade() para as checagens de isolamento de tenant.
        authentication.setDetails(jwt.get().getClaim("cidade").asString());

        SecurityContextHolder.getContext().setAuthentication(authentication);
        filterChain.doFilter(request, response);
    }

    private Optional<Cidadao> buscarCidadao(DecodedJWT jwt) {
        Integer id = jwt.getClaim("id").asInt();
        if (id == null) {
            return Optional.empty();
        }
        return cidadaoRepository.findById(id.longValue());
    }

    private static String authorityDe(String perfil) {
        if (perfil == null || perfil.isBlank()) {
            return "ROLE_" + PERFIL_PADRAO;
        }
        String normalizado = Normalizer.normalize(perfil, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");

        return "ROLE_" + (normalizado.isBlank() ? PERFIL_PADRAO : normalizado);
    }

    private Optional<String> recuperarToken(HttpServletRequest request) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization != null && authorization.startsWith(PREFIXO)) {
            String token = authorization.substring(PREFIXO.length()).trim();
            if (!token.isEmpty()) {
                return Optional.of(token);
            }
        }

        // Fallback para o painel web: o access token chega em cookie HttpOnly.
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE_ACCESS_TOKEN.equals(cookie.getName())
                        && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                    return Optional.of(cookie.getValue());
                }
            }
        }

        return Optional.empty();
    }

    private void responder(HttpServletResponse response, HttpStatus status, String mensagem) throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"mensagem\":\"" + mensagem + "\"}");
    }
}
