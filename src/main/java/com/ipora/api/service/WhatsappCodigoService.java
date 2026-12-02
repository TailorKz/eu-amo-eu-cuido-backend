package com.ipora.api.service;

import com.twilio.rest.api.v2010.account.Message;
import com.twilio.type.PhoneNumber;
import com.ipora.api.util.TelefoneUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Envio de código OTP por WhatsApp usando o template aprovado no Twilio
 * ({@code twilio.whatsapp.content.sid}) e o número de origem
 * ({@code twilio.whatsapp.number}).
 */
@Service
public class WhatsappCodigoService implements CodigoNotificacaoService {

    private static final Logger log = LoggerFactory.getLogger(WhatsappCodigoService.class);

    private final String twilioWhatsappNumber;
    private final String whatsappContentSid;

    public WhatsappCodigoService(
            @Value("${twilio.whatsapp.number}") String twilioWhatsappNumber,
            @Value("${twilio.whatsapp.content.sid}") String whatsappContentSid) {
        this.twilioWhatsappNumber = twilioWhatsappNumber;
        this.whatsappContentSid = whatsappContentSid;
    }

    @Override
    public void enviarCodigo(String telefone, String codigo) {
        String from = formatarOrigem(twilioWhatsappNumber);
        String telefoneNormalizado = formatarNumero(telefone);
        String to = "whatsapp:" + telefoneNormalizado;

        try {
            Message message = Message.creator(
                    new PhoneNumber(to),
                    new PhoneNumber(from),
                    "" // body vazio ao usar content sid
            )
                    .setContentSid(whatsappContentSid)
                    .setContentVariables("{\"1\":\"" + codigo + "\"}")
                    .create();

            log.info("WhatsApp de OTP enviado para {} (Content SID: {}, Message SID: {})",
                    TelefoneUtil.mascararTelefone(to), whatsappContentSid, message.getSid());
        } catch (Exception e) {
            log.error("Erro ao enviar WhatsApp de OTP para {} (Content SID: {}): {}",
                    TelefoneUtil.mascararTelefone(to), whatsappContentSid, e.getMessage(), e);
        }
    }

    /** Garante o prefixo {@code whatsapp:} no número de origem. */
    private String formatarOrigem(String origem) {
        if (origem == null || origem.isBlank()) {
            return "whatsapp:";
        }
        return origem.startsWith("whatsapp:") ? origem : "whatsapp:" + origem;
    }

    /** Normaliza o destino para o formato internacional {@code +55DDDNumero}. */
    private String formatarNumero(String numeroDestino) {
        String digitos = numeroDestino == null ? "" : numeroDestino.replaceAll("[^0-9]", "");
        if (!digitos.startsWith("55")) {
            digitos = "55" + digitos;
        }
        return "+" + digitos;
    }
}
