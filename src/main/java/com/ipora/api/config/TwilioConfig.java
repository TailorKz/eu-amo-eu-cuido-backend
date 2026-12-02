package com.ipora.api.config;

import com.twilio.Twilio;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/**
 * Inicializa o SDK do Twilio uma única vez com as credenciais da conta.
 *
 * Os serviços de notificação ({@code SmsCodigoService} e
 * {@code WhatsappCodigoService}) apenas consultam os números de origem
 * configurados, sem repetir o bootstrap global do SDK.
 */
@Configuration
public class TwilioConfig {

    private final String accountSid;
    private final String authToken;

    public TwilioConfig(
            @Value("${twilio.account.sid}") String accountSid,
            @Value("${twilio.auth.token}") String authToken) {
        this.accountSid = accountSid;
        this.authToken = authToken;
    }

    @PostConstruct
    public void init() {
        Twilio.init(accountSid, authToken);
    }
}
