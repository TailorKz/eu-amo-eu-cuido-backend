package com.ipora.api.service;

import com.ipora.api.domain.Cidadao;
import com.ipora.api.domain.RefreshToken;
import com.ipora.api.repository.RefreshTokenRepository;
import com.ipora.api.util.HashUtil;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class RefreshTokenService {

    private static final String PERFIL_PADRAO = "CIDADAO";

    private final RefreshTokenRepository repository;
    private final int expiracaoDias;

    public RefreshTokenService(
            RefreshTokenRepository repository,
            @Value("${api.security.refresh-token.expiracao-dias:30}") int expiracaoDias) {
        this.repository = repository;
        this.expiracaoDias = expiracaoDias;
    }

    /**
     * Gera um refresh token opaco (UUID), guarda apenas o hash SHA-256 e devolve
     * o token em texto puro para o cliente. Expiracao padrao de 30 dias.
     */
    public String criar(Cidadao usuario) {
        String token = UUID.randomUUID().toString();

        RefreshToken rt = new RefreshToken();
        rt.setTokenHash(HashUtil.sha256(token));
        rt.setUsuarioId(usuario.getId());
        rt.setPerfil(usuario.getPerfil() != null ? usuario.getPerfil() : PERFIL_PADRAO);
        rt.setCidade(usuario.getCidade() != null ? usuario.getCidade() : "");
        rt.setDataExpiracao(LocalDateTime.now().plusDays(expiracaoDias));
        repository.save(rt);

        return token;
    }

    /**
     * Busca um refresh token valido. Retorna vazio quando o token nao existe,
     * esta invalidado ou expirou. IMPORTANTE: nao filtra {@code usado}; o
     * chamador (AuthController) precisa detectar a reutilizacao de um token ja
     * rotacionado para revogar a familia inteira.
     */
    public Optional<RefreshToken> buscarValido(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return repository.findByTokenHash(HashUtil.sha256(token))
                .filter(rt -> !rt.isInvalidado())
                .filter(rt -> rt.getDataExpiracao() != null
                        && rt.getDataExpiracao().isAfter(LocalDateTime.now()));
    }

    /** Marca o token como usado e registra qual hash o substituiu na rotacao. */
    public void usar(RefreshToken rt, String novoTokenHash) {
        rt.setUsado(true);
        rt.setSubstituidoPor(novoTokenHash);
        repository.save(rt);
    }

    /** Invalida todos os refresh tokens ativos do usuario (logout global). */
    public void revogarTodosDoUsuario(Long usuarioId) {
        List<RefreshToken> ativos = repository.findByUsuarioIdAndInvalidadoFalse(usuarioId);
        for (RefreshToken rt : ativos) {
            rt.setInvalidado(true);
        }
        repository.saveAll(ativos);
    }

    /** Invalida um token especifico, dado o seu hash SHA-256. */
    public void revogar(String tokenHash) {
        repository.findByTokenHash(tokenHash).ifPresent(rt -> {
            rt.setInvalidado(true);
            repository.save(rt);
        });
    }
}
