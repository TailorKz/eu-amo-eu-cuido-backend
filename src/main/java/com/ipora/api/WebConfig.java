package com.ipora.api;

import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final List<String> allowedOriginPatterns;

    public WebConfig(
            @Value("${app.cors.origins:"
                    + "https://app-euamoeucuido.com.br,"
                    + "https://*.app-euamoeucuido.com.br,"
                    + "http://localhost:5173,"
                    + "http://localhost:8081}")
            String allowedOrigins) {
        List<String> origens = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origem -> !origem.isEmpty())
                .toList();

        // REJEICAO DE ORIGENS INVALIDAS NO STARTUP: a origem curinga "*" combinada
        // com allowCredentials(true) refletiria QUALQUER origem, anulando a
        // protecao de CORS. Preferimos falhar a inicializacao do que subir
        // silenciosamente com essa brecha. Origens vazias ja foram descartadas.
        if (origens.stream().anyMatch("*"::equals)) {
            throw new IllegalStateException(
                    "Configuracao CORS invalida: a origem '*' nao e permitida quando credentials estao habilitados. "
                            + "Configure as origens explicitamente em app.cors.origins.");
        }

        this.allowedOriginPatterns = origens;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns(allowedOriginPatterns.toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS", "HEAD")
                .allowedHeaders("*")
                .exposedHeaders("Content-Disposition")
                // Necessario para o painel enviar/receber os cookies HttpOnly
                // (axios com withCredentials = true).
                .allowCredentials(true)
                .maxAge(3600);
    }
}
