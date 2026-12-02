package com.ipora.api.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * Denylist de access tokens revogados (logout). Guarda apenas o hash SHA-256 do
 * token e a data em que ele expira. O SecurityFilter consulta esta tabela antes
 * de autenticar: se o token ainda estiver dentro da validade e constar aqui, a
 * requisicao recebe 401.
 */
@Entity
@Table(name = "token_revogado")
public class TokenRevogado {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 512)
    private String tokenHash;

    @Column(nullable = false)
    private LocalDateTime dataExpiracao;

    public TokenRevogado() {
    }

    public TokenRevogado(String tokenHash, LocalDateTime dataExpiracao) {
        this.tokenHash = tokenHash;
        this.dataExpiracao = dataExpiracao;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    public LocalDateTime getDataExpiracao() {
        return dataExpiracao;
    }

    public void setDataExpiracao(LocalDateTime dataExpiracao) {
        this.dataExpiracao = dataExpiracao;
    }
}
