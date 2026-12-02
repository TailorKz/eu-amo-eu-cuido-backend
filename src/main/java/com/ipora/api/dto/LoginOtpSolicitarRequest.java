package com.ipora.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Corpo de entrada da solicitacao de OTP para login sem senha.
 */
@Data
@NoArgsConstructor
public class LoginOtpSolicitarRequest {

    @NotBlank(message = "Telefone e obrigatorio.")
    @Pattern(regexp = "\\d{10,11}", message = "Telefone invalido (apenas digitos, com DDD).")
    private String telefone;

    @NotBlank(message = "Cidade e obrigatoria.")
    private String cidade;

    // Canal de envio do OTP (WHATSAPP por padrao quando ausente/invalido).
    private String canal;
}
