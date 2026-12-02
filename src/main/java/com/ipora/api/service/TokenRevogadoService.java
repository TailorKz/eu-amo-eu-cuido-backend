package com.ipora.api.service;

import com.ipora.api.domain.TokenRevogado;
import com.ipora.api.repository.TokenRevogadoRepository;
import com.ipora.api.util.HashUtil;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Gerencia a denylist de access tokens revogados. O token e guardado apenas como
 * hash SHA-256, junto da data de expiracao original do JWT: quando a validade
 * natural do token termina, o registro deixa de bloquear (e pode ser limpo).
 */
@Service
public class TokenRevogadoService {

    private static final int FALLBACK_EXPIRACAO_MINUTOS = 15;

    private final TokenRevogadoRepository repository;
    private final TokenService tokenService;

    public TokenRevogadoService(TokenRevogadoRepository repository, TokenService tokenService) {
        this.repository = repository;
        this.tokenService = tokenService;
    }

    /** Adiciona o token a denylist, usando a expiracao real do JWT quando possivel. */
    public void revogar(String token) {
        if (token == null || token.isBlank()) {
            return;
        }

        String hash = HashUtil.sha256(token);
        if (repository.findByTokenHash(hash).isPresent()) {
            return; // ja estava revogado
        }

        LocalDateTime expiracao = tokenService.extrairDataExpiracao(token)
                .map(instant -> LocalDateTime.ofInstant(instant, ZoneId.systemDefault()))
                .orElse(LocalDateTime.now().plusMinutes(FALLBACK_EXPIRACAO_MINUTOS));

        repository.save(new TokenRevogado(hash, expiracao));
    }

    /** Verdadeiro se o token esta na denylist e ainda nao teria expirado. */
    public boolean estaRevogado(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }

        Optional<TokenRevogado> revogado = repository.findByTokenHash(HashUtil.sha256(token));
        return revogado.isPresent()
                && revogado.get().getDataExpiracao() != null
                && revogado.get().getDataExpiracao().isAfter(LocalDateTime.now());
    }
}
