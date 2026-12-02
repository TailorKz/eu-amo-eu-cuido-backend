package com.ipora.api.domain;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Canal pelo qual o código OTP é enviado.
 *
 * O WhatsApp é o canal padrão do app. O valor recebido no parâmetro {@code canal}
 * pode vir com case e acentos variados, por isso a conversão normaliza antes de
 * comparar (ex: "whatsapp", "WHATSAPP" e "whats" viram WHATSAPP; "sms" vira SMS).
 */
public enum CanalNotificacao {

    WHATSAPP,
    SMS;

    /**
     * Converte uma String para o enum, ignorando case, acentos e espaços.
     * Valores nulos, vazios ou desconhecidos caem no padrão (WHATSAPP).
     */
    public static CanalNotificacao fromString(String valor) {
        if (valor == null || valor.isBlank()) {
            return WHATSAPP;
        }

        String normalizado = Normalizer.normalize(valor, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .trim()
                .toUpperCase(Locale.ROOT);

        if (normalizado.startsWith("WHATS")) {
            return WHATSAPP;
        }
        if ("SMS".equals(normalizado)) {
            return SMS;
        }

        return WHATSAPP;
    }
}
