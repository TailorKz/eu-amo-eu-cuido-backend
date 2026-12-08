package com.ipora.api.config;

import com.ipora.api.repository.CidadaoRepository;
import com.ipora.api.repository.ConfiguracaoGlobalRepository;
import com.ipora.api.service.TokenRevogadoService;
import com.ipora.api.service.TokenService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity // Habilita @PreAuthorize nos controllers (Perfis.*)
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilter securityFilter(TokenService tokenService, CidadaoRepository cidadaoRepository,
            TokenRevogadoService tokenRevogadoService) {
        return new SecurityFilter(tokenService, cidadaoRepository, tokenRevogadoService);
    }

    @Bean
    public FilterRegistrationBean<SecurityFilter> securityFilterRegistration(SecurityFilter securityFilter) {
        FilterRegistrationBean<SecurityFilter> registration = new FilterRegistrationBean<>(securityFilter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public ManutencaoFilter manutencaoFilter(ConfiguracaoGlobalRepository configuracaoGlobalRepository) {
        return new ManutencaoFilter(configuracaoGlobalRepository);
    }

    // Impede o registro automatico do filtro no container servlet: ele roda apenas
    // dentro da cadeia de seguranca (addFilterAfter abaixo), evitando execucao dupla.
    @Bean
    public FilterRegistrationBean<ManutencaoFilter> manutencaoFilterRegistration(ManutencaoFilter manutencaoFilter) {
        FilterRegistrationBean<ManutencaoFilter> registration = new FilterRegistrationBean<>(manutencaoFilter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, SecurityFilter securityFilter,
            ManutencaoFilter manutencaoFilter) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        .frameOptions(frameOptions -> frameOptions.deny())
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'self'"))
                        .xssProtection(xss -> xss.disable()) // modern browsers rely on CSP
                        .contentTypeOptions(contentTypeOptions -> {})
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/refresh").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login-otp/validar-usuario").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login-otp/solicitar").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login-otp/validar").permitAll()

                        .requestMatchers(HttpMethod.POST, "/api/cidadaos/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/cidadaos/cadastrar").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/cidadaos/enviar-otp-cadastro").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/cidadaos/v2/enviar-otp-cadastro").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/cidadaos/v2/validar-otp-cadastro").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/cidadaos/recuperar-senha/solicitar").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/cidadaos/recuperar-senha/validar-codigo").permitAll()
                        .requestMatchers(HttpMethod.PUT, "/api/cidadaos/recuperar-senha/alterar").permitAll()

                        .requestMatchers(HttpMethod.GET, "/api/configuracoes").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/configuracoes/todas").permitAll()

                        .requestMatchers(HttpMethod.GET, "/api/configuracao-global/manutencao").permitAll()

                        .requestMatchers(HttpMethod.GET, "/api/versao").permitAll()

                        .anyRequest().authenticated()
                )
                // 403 volta em text/plain, igual ao que os controllers devolviam
                // antes com ResponseEntity.status(403).body("..."), para nao
                // alterar o formato consumido pelo painel e pelo app.
                // Sem token em endpoint protegido -> 401 (o interceptor do axios trata 401).
                // Endpoints permitAll continuam acessiveis sem token.
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(naoAutenticado())
                        .accessDeniedHandler(acessoNegado()))
                .addFilterBefore(securityFilter, UsernamePasswordAuthenticationFilter.class)
                // O SecurityFilter autentica o token JWT antes; aqui o ManutencaoFilter
                // ja enxerga o perfil do usuario no SecurityContext para liberar o SUPER_ADMIN.
                .addFilterAfter(manutencaoFilter, SecurityFilter.class);

        return http.build();
    }

    @Bean
    public AuthenticationEntryPoint naoAutenticado() {
        return (request, response, ex) -> {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"mensagem\":\"Token não encontrado.\"}");
        };
    }

    @Bean
    public AccessDeniedHandler acessoNegado() {
        return (request, response, ex) -> {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write("Acesso negado.");
        };
    }
}
