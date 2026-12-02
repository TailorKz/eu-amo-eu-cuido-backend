package com.ipora.api.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "setor")
public class Setor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String nome;
    private String icone;

    // Link externo opcional. Quando preenchido, o botao do setor no app abre
    // este link em vez de iniciar uma nova solicitacao.
    private String link;

    // Coluna para identificar de qual cidade Ǹ este setor
    private String cidade;

    // Posicao do setor na lista exibida no app. Antes a ordem vinha do ID
    // (ordem de insercao), o que nao permitia reordenar pelo painel.
    // Nullable de proposito: setores ja gravados ficam com ordem nula e sao
    // listados no fim, sem quebrar o app publicado.
    private Integer ordem;

    public Setor() {}

    // Atualizado o construtor para receber a cidade
    public Setor(String nome, String icone, String cidade) {
        this.nome = nome;
        this.icone = icone;
        this.cidade = cidade;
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