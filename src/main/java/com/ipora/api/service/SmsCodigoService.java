package com.ipora.api.service;

import com.twilio.rest.api.v2010.account.Message;
import com.twilio.type.PhoneNumber;
import com.ipora.api.util.TelefoneUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Envio de código OTP por SMS usando o número Twilio configurado em
 * {@code twilio.phone.number}.
 */
@Service
public class SmsCodigoService implements CodigoNotificacaoService {

    private static final Logger log = LoggerFactory.getLogger(SmsCodigoService.class);

    private final String twilioPhoneNumber;

    public SmsCodigoService(@Value("${twilio.phone.number}") String twilioPhoneNumber) {
        this.twilioPhoneNumber = twilioPhoneNumber;
    }

    @Override
    public void enviarCodigo(String telefone, String codigo) {
        String numeroDestino = formatarNumero(telefone);

        String textoMensagem = "<#> " + codigo
                + " e o seu codigo do Eu Amo Eu Cuido. Nao compartilhe com ninguem.";

        try {
            Message message = Message.creator(
                    new PhoneNumber(numeroDestino),
                    new PhoneNumber(twilioPhoneNumber),
                    textoMensagem
            ).create();

            log.info("SMS de OTP enviado para {} (SID: {})", TelefoneUtil.mascararTelefone(numeroDestino), message.getSid());
        } catch (Exception e) {
            log.error("Erro ao enviar SMS de OTP para {}: {}", TelefoneUtil.mascararTelefone(numeroDestino), e.getMessage(), e);
        }
    }

    private String formatarNumero(String numeroDestino) {
        if (numeroDestino != null && !numeroDestino.startsWith("+55")) {
            return "+55" + numeroDestino;
        }
        return numeroDestino;
    }
}
