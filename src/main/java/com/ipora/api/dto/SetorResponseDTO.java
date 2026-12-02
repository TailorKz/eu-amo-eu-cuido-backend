package com.ipora.api.dto;

import com.ipora.api.domain.Setor;

/**
 * Representacao segura de um setor nas respostas de escrita (POST/PUT).
 *
 * <p>Espelha exatamente os campos que o painel e o app ja consomem, sem expor a
 * entidade JPA diretamente. Manter o contrato identico ao da entidade evita
 * quebrar quem ja le {@code id}, {@code nome}, {@code icone}, {@code link},
 * {@code cidade} e {@code ordem}.
 */
public class SetorResponseDTO {

    private Long id;
    private String nome;
    private String icone;
    private String link;
    private String cidade;
    private Integer ordem;

    public SetorResponseDTO() {
    }

    public SetorResponseDTO(Setor setor) {
        this.id = setor.getId();
        this.nome = setor.getNome();
        this.icone = setor.getIcone();
        this.link = setor.getLink();
        this.cidade = setor.getCidade();
        this.ordem = setor.getOrdem();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getNome() { return nome; }
    public void setNome(String nome) { this.nome = nome; }

    public String getIcone() { return icone; }
    public void setIcone(String icone) { this.icone = icone; }

    public String getLink() { return link; }
    public void setLink(String link) { this.link = link; }

    public String getCidade() { return cidade; }
    public void setCidade(String cidade) { this.cidade = cidade; }

    public Integer getOrdem() { return ordem; }
    public void setOrdem(Integer ordem) { this.ordem = ordem; }
}
