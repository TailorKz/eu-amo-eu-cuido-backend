package com.ipora.api.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CidadaoResponseDTO {

    private Long id;
    private String nome;
    private String telefone;
    private String perfil;
    private String setorAtuacao;
    private String cidade;
    private Boolean bloqueado;
    private String token;

    // Aceite de Termos de Uso e Política de Privacidade
    private Boolean termosAceito;
    private String versaoTermos;
    private LocalDateTime dataAceiteTermos;

    // Construtor que converte a Entidade real para DTO seguro
    public CidadaoResponseDTO(Cidadao cidadao) {
        this.id = cidadao.getId();
        this.nome = cidadao.getNome();
        this.telefone = cidadao.getTelefone();
        this.perfil = cidadao.getPerfil();
        this.setorAtuacao = cidadao.getSetorAtuacao();
        this.cidade = cidadao.getCidade();
        this.bloqueado = cidadao.getBloqueado();
        this.termosAceito = cidadao.getTermosAceito();
        this.versaoTermos = cidadao.getVersaoTermos();
        this.dataAceiteTermos = cidadao.getDataAceiteTermos();
    }
}