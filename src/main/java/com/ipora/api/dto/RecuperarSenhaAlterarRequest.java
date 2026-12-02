package com.ipora.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Corpo de entrada para a troca de senha no fluxo "esqueci a senha".
 * A nova senha deixa de trafegar como query param e passa a vir no body.
 */
@Data
@NoArgsConstructor
public class RecuperarSenhaAlterarRequest {

    @NotBlank(message = "Nova senha e obrigatoria.")
    @Size(min = 8, max = 100, message = "Nova senha deve ter pelo menos 8 caracteres.")
    private String novaSenha;
}
