package com.ipora.api.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Corpo do pedido de refresh e de logout: traz o refresh token opaco.
 * Em logout o campo e opcional (o painel usa cookie HttpOnly).
 */
@Data
@NoArgsConstructor
public class RefreshTokenRequest {

    private String refreshToken;
}
