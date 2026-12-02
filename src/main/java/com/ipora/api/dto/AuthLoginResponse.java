package com.ipora.api.dto;

import com.ipora.api.domain.CidadaoResponseDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Resposta do fluxo de autenticacao novo (app novo e painel web).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuthLoginResponse {

    private String accessToken;
    private String refreshToken;
    private long expiresIn;
    private CidadaoResponseDTO usuario;
}
