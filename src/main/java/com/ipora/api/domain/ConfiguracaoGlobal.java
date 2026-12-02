package com.ipora.api.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Flag global de "Sistema em Manutenção".
 *
 * Existe um único registro nesta tabela (o controller lê/grava sempre o
 * primeiro). Quando {@code emManutencao} é true, o app mobile e o painel web
 * mostram a tela de manutenção em vez do sistema normal, exceto para
 * SUPER_ADMIN, que continua acessando o painel para desligar a manutenção.
 */
@Entity
@Table(name = "configuracao_global")
public class ConfiguracaoGlobal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private boolean emManutencao = false;

    @Column(columnDefinition = "TEXT")
    private String mensagemManutencao = "O sistema está temporariamente em manutenção. Voltaremos em breve.";

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public boolean isEmManutencao() {
        return emManutencao;
    }

    public void setEmManutencao(boolean emManutencao) {
        this.emManutencao = emManutencao;
    }

    public String getMensagemManutencao() {
        return mensagemManutencao;
    }

    public void setMensagemManutencao(String mensagemManutencao) {
        this.mensagemManutencao = mensagemManutencao;
    }
}
