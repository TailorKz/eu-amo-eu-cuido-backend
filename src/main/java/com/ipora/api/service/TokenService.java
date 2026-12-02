package com.ipora.api.service;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTCreationException;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.ipora.api.domain.Cidadao;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class TokenService {

    private static final String ISSUER = "eu-amo-eu-cuido-api";
    private static final String PERFIL_PADRAO = "CIDADAO";
    private static final int TAMANHO_MINIMO_SEGREDO = 32;

    private final Algorithm algoritmo;
    private final Algorithm algoritmoAnterior;
    private final Duration expiracao;
    private final Duration expiracaoAccessToken;

    public TokenService(
            @Value("${api.security.token.secret}") String secret,
            @Value("${api.security.token.secret-anterior:}") String secretAnterior,
            @Value("${api.security.token.expiracao-horas:8760}") long expiracaoHoras,
            @Value("${api.security.token.access-expiracao-minutos:15}") long accessExpiracaoMinutos) {

        if (secret == null || secret.isBlank() || secret.length() < TAMANHO_MINIMO_SEGREDO) {
            throw new IllegalStateException(
                    "api.security.token.secret nao definida ou com menos de " + TAMANHO_MINIMO_SEGREDO
                            + " caracteres. Defina a variavel de ambiente API_SECURITY_TOKEN_SECRET "
                            + "com um segredo aleatorio (ex: openssl rand -base64 48).");
        }
        if (expiracaoHoras <= 0) {
            throw new IllegalStateException("api.security.token.expiracao-horas deve ser maior que zero.");
        }
        if (accessExpiracaoMinutos <= 0) {
            throw new IllegalStateException("api.security.token.access-expiracao-minutos deve ser maior que zero.");
        }

        this.algoritmo = Algorithm.HMAC256(secret);
        this.algoritmoAnterior = (secretAnterior == null || secretAnterior.isBlank())
                ? null
                : Algorithm.HMAC256(secretAnterior);
        this.expiracao = Duration.ofHours(expiracaoHoras);
        this.expiracaoAccessToken = Duration.ofMinutes(accessExpiracaoMinutos);
    }

    /**
     * Token de sessao longo (1 ano por padrao). Mantido INTOCADO por
     * compatibilidade com o app antigo publicado nas lojas.
     */
    public String gerarToken(Cidadao cidadao) {
        return gerarTokenComExpiracao(cidadao, expiracao);
    }

    /**
     * Access token curto (15 minutos por padrao) para o novo fluxo com
     * refresh token rotation.
     */
    public String gerarAccessToken(Cidadao cidadao) {
        return gerarTokenComExpiracao(cidadao, expiracaoAccessToken);
    }

    private String gerarTokenComExpiracao(Cidadao cidadao, Duration expiracao) {
        try {
            return JWT.create()
                    .withIssuer(ISSUER)
                    .withSubject(cidadao.getTelefone())
                    .withClaim("id", cidadao.getId())
                    .withClaim("perfil", cidadao.getPerfil() != null ? cidadao.getPerfil() : PERFIL_PADRAO)
                    .withClaim("cidade", cidadao.getCidade() != null ? cidadao.getCidade() : "")
                    .withExpiresAt(Instant.now().plus(expiracao))
                    .sign(algoritmo);
        } catch (JWTCreationException exception) {
            throw new RuntimeException("Erro ao gerar token JWT", exception);
        }
    }

    /**
     * Devolve o instante de expiracao (claim {@code exp}) de um token, sem
     * lancar excecao. Usado pela denylist para saber ate quando bloquear.
     */
    public java.util.Optional<Instant> extrairDataExpiracao(String token) {
        if (token == null || token.isBlank()) {
            return java.util.Optional.empty();
        }
        java.util.Optional<DecodedJWT> jwt = verificar(algoritmo, token);
        if (jwt.isPresent() || algoritmoAnterior == null) {
            return jwt.map(DecodedJWT::getExpiresAt).map(java.util.Date::toInstant);
        }
        return verificar(algoritmoAnterior, token)
                .map(DecodedJWT::getExpiresAt)
                .map(java.util.Date::toInstant);
    }

    public Optional<DecodedJWT> validar(String tokenJWT) {
        if (tokenJWT == null || tokenJWT.isBlank()) {
            return Optional.empty();
        }
        Optional<DecodedJWT> token = verificar(algoritmo, tokenJWT);
        if (token.isPresent() || algoritmoAnterior == null) {
            return token;
        }
        return verificar(algoritmoAnterior, tokenJWT);
    }

    private Optional<DecodedJWT> verificar(Algorithm algoritmo, String tokenJWT) {
        try {
            return Optional.of(JWT.require(algoritmo)
                    .withIssuer(ISSUER)
                    .build()
                    .verify(tokenJWT));
        } catch (JWTVerificationException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }
}
