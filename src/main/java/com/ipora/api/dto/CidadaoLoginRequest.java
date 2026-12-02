package com.ipora.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Corpo de entrada do login pelo app e pelo painel.
 */
@Data
@NoArgsConstructor
public class CidadaoLoginRequest {

    @NotBlank(message = "Telefone e obrigatorio.")
    @Pattern(regexp = "\\d{10,11}", message = "Telefone invalido (apenas digitos, com DDD).")
    private String telefone;

    @NotBlank(message = "Senha e obrigatoria.")
    private String senha;

    @NotBlank(message = "Cidade e obrigatoria.")
    private String cidade;
}
