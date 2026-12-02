package com.ipora.api.util;

/**
 * Utilidades para tratamento seguro de numeros de telefone em logs.
 *
 * <p>Telefone e dado pessoal (LGPD). Logar o numero completo expoe o titular em
 * caso de vazamento de logs. O {@link #mascararTelefone(String)} preserva apenas
 * os ultimos 4 digitos, suficientes para correlacionar eventos no diagnostico
 * sem revelar a identidade.
 */
public final class TelefoneUtil {

    private TelefoneUtil() {
    }

    /**
     * Mascara um telefone mantendo somente os ultimos 4 digitos.
     *
     * <p>Ex.: {@code "+5549999991234"} vira {@code "****1234"}. Entradas nulas,
     * vazias ou curtas demais viram {@code "****"} (nunca revelam o conteudo).
     *
     * @param telefone numero (pode conter mascara, espacos ou prefixo internacional)
     * @return versao mascarada para exibicao em logs
     */
    public static String mascararTelefone(String telefone) {
        if (telefone == null || telefone.isBlank()) {
            return "****";
        }
        String digitos = telefone.replaceAll("[^0-9]", "");
        if (digitos.length() <= 4) {
            return "****";
        }
        return "****" + digitos.substring(digitos.length() - 4);
    }
}
