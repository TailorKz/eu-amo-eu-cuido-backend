package com.ipora.api.dto;

import com.ipora.api.domain.Cidadao;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Resumo seguro de um cidadao para a Gestao de Perfis do painel web.
 *
 * <p>Exposto no lugar da entidade completa (que carrega senha, pushToken,
 * dados de aceite de termos e IP), evitando o vazamento de dados sensiveis.
 * A {@code dataCadastro} viaja como {@code String} em formato ISO-8601 para
 * facilitar a ordenacao e exibicao no frontend.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CidadaoResumoDTO {

    private Long id;
    private String nome;
    private String telefone;
    private String perfil;
    private String setorAtuacao;
    private Boolean bloqueado;
    private String dataCadastro;

    public CidadaoResumoDTO(Cidadao cidadao) {
        this.id = cidadao.getId();
        this.nome = cidadao.getNome();
        this.telefone = cidadao.getTelefone();
        this.perfil = cidadao.getPerfil();
        this.setorAtuacao = cidadao.getSetorAtuacao();
        this.bloqueado = cidadao.getBloqueado();
        this.dataCadastro = cidadao.getDataCadastro() == null
                ? null
                : cidadao.getDataCadastro().toString();
    }
}
