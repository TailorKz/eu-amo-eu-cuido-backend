package com.ipora.api.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
// NOVA REGRA: O mesmo telefone não pode se repetir NA MESMA CIDADE
@Table(name = "tb_cidadao", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"telefone", "cidade"})
})
public class Cidadao {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String nome;

    @Column(nullable = false)
    private String telefone;

    // WRITE_ONLY, e nao @JsonIgnore: bloqueia a saida do hash BCrypt em
    // respostas JSON, mas CONTINUA lendo a senha nos @RequestBody.
    // Com @JsonIgnore o Jackson ignorava o campo tambem na desserializacao e
    // `senha` chegava null em /login e /cadastrar, quebrando o acesso.
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String senha;


    private java.time.LocalDateTime expiracaoCodigo;

//  NOVAS COLUNAS PARA O SISTEMA WEB

    // Define o poder do usuário: "CIDADAO", "FUNCIONARIO", "GESTOR_SETOR", "SUPER_ADMIN"
    private String perfil = "CIDADAO";

    // Se for um Gestor ou Funcionário, diz de qual setor ele é (ex: "Infraestrutura").
    // Para Cidadão e Super Admin, isso ficará vazio (null).
    private String setorAtuacao;

    private String cidade;

    private LocalDateTime dataCadastro = LocalDateTime.now();

    // Campo para guardar o código gerado temporariamente
    private String codigoVerificacao;

    // Token para enviar notificações Push para o telemóvel
    private String pushToken;

    private Boolean bloqueado = false;

    // ==========================================
    // ACEITE DE TERMOS DE USO E POLÍTICA DE PRIVACIDADE
    // ==========================================
    // Registra a prova do aceite: quem aceitou, quando, qual versão e de qual IP.

    private Boolean termosAceito = false;

    private LocalDateTime dataAceiteTermos;

    private String versaoTermos;

    private String ipAceiteTermos;

    public Boolean getBloqueado() { return bloqueado; }
    public void setBloqueado(Boolean bloqueado) { this.bloqueado = bloqueado; }
}

