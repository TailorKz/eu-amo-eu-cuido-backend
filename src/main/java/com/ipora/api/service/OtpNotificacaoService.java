package com.ipora.api.service;

import com.ipora.api.domain.CanalNotificacao;
import org.springframework.stereotype.Service;

/**
 * Fachada de envio de OTP. Escolhe a implementação correta de acordo com o
 * canal solicitado pelo app (WHATSAPP por padrão).
 *
 * Sem fallback automático: o backend respeita o canal pedido. Caso o envio
 * falhe, o erro é registrado pela implementação escolhida e o app decide o que
 * fazer (por exemplo, reenviar por SMS).
 */
@Service
public class OtpNotificacaoService {

    private final SmsCodigoService smsCodigoService;
    private final WhatsappCodigoService whatsappCodigoService;

    public OtpNotificacaoService(
            SmsCodigoService smsCodigoService,
            WhatsappCodigoService whatsappCodigoService) {
        this.smsCodigoService = smsCodigoService;
        this.whatsappCodigoService = whatsappCodigoService;
    }

    public void enviarCodigo(String telefone, String codigo, CanalNotificacao canal) {
        CanalNotificacao canalEfetivo = canal == null ? CanalNotificacao.WHATSAPP : canal;

        if (canalEfetivo == CanalNotificacao.WHATSAPP) {
            whatsappCodigoService.enviarCodigo(telefone, codigo);
        } else {
            smsCodigoService.enviarCodigo(telefone, codigo);
        }
    }
}
