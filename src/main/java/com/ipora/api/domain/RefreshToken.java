package com.ipora.api.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * Refresh token de longa duracao com rotacao (refresh token rotation).
 *
 * <p>Nunca guardamos o token em texto puro: apenas o hash SHA-256. O token em si
 * viaja uma unica vez para o cliente e nunca mais volta ao servidor em claro.
 *
 * <p>Campos de controle:
 * <ul>
 *   <li>{@code usado}: marca que o token ja foi rotacionado (nao pode ser usado de novo);</li>
 *   <li>{@code invalidado}: revogado (logout ou revogacao em massa);</li>
 *   <li>{@code substituidoPor}: hash do novo token que o substituiu na rotacao.</li>
 * </ul>
 */
@Entity
@Table(name = "refresh_token")
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 512)
    private String tokenHash;

    @Column(nullable = false)
    private Long usuarioId;

    @Column(nullable = false)
    private String perfil;

    @Column(nullable = false)
    private String cidade;

    @Column(nullable = false)
    private LocalDateTime dataCriacao = LocalDateTime.now();

    @Column(nullable = false)
    private LocalDateTime dataExpiracao;

    private boolean usado = false;
    private boolean invalidado = false;

    /** tokenHash do novo token que o substituiu na rotacao. */
    private String substituidoPor;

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

    public Long getUsuarioId() {
        return usuarioId;
    }

    public void setUsuarioId(Long usuarioId) {
        this.usuarioId = usuarioId;
    }

    public String getPerfil() {
        return perfil;
    }

    public void setPerfil(String perfil) {
        this.perfil = perfil;
    }

    public String getCidade() {
        return cidade;
    }

    public void setCidade(String cidade) {
        this.cidade = cidade;
    }

    public LocalDateTime getDataCriacao() {
        return dataCriacao;
    }

    public void setDataCriacao(LocalDateTime dataCriacao) {
        this.dataCriacao = dataCriacao;
    }

    public LocalDateTime getDataExpiracao() {
        return dataExpiracao;
    }

    public void setDataExpiracao(LocalDateTime dataExpiracao) {
        this.dataExpiracao = dataExpiracao;
    }

    public boolean isUsado() {
        return usado;
    }

    public void setUsado(boolean usado) {
        this.usado = usado;
    }

    public boolean isInvalidado() {
        return invalidado;
    }

    public void setInvalidado(boolean invalidado) {
        this.invalidado = invalidado;
    }

    public String getSubstituidoPor() {
        return substituidoPor;
    }

    public void setSubstituidoPor(String substituidoPor) {
        this.substituidoPor = substituidoPor;
    }
}
