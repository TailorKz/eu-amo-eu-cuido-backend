package com.ipora.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Corpo de entrada do cadastro de cidadao pelo app. Os campos opcionais
 * (termosAceito/versaoTermos) sao mantidos para compatibilidade com o app
 * publicado: o servidor so grava o aceite quando o request indica aceite
 * explicito (ver CidadaoController#preencherAceiteTermos).
 */
@Data
@NoArgsConstructor
public class CidadaoCadastroRequest {

    @NotBlank(message = "Nome e obrigatorio.")
    @Size(min = 3, max = 120, message = "Nome deve ter entre 3 e 120 caracteres.")
    private String nome;

    @NotBlank(message = "Telefone e obrigatorio.")
    @Pattern(regexp = "\\d{10,11}", message = "Telefone invalido (apenas digitos, com DDD).")
    private String telefone;

    @NotBlank(message = "Senha e obrigatoria.")
    @Size(min = 8, max = 100, message = "Senha deve ter pelo menos 8 caracteres.")
    private String senha;

    @NotBlank(message = "Cidade e obrigatoria.")
    private String cidade;

    // Opcionais (aceite de termos): mantidos por compatibilidade com o app antigo.
    private Boolean termosAceito;
    private String versaoTermos;
}
