package com.ipora.api.service;

/**
 * Contrato comum para envio de código de verificação (OTP).
 *
 * Cada implementação entrega o código por um canal diferente
 * (SMS via Twilio, WhatsApp via Twilio, etc).
 */
public interface CodigoNotificacaoService {

    void enviarCodigo(String telefone, String codigo);
}
