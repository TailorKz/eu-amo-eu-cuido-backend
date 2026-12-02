package com.ipora.api.config;

import java.text.Normalizer;
import java.util.Locale;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Acesso ao usuario autenticado atual.
 *
 * O principal da autenticacao e o ID do cidadao (ver SecurityFilter). Estes
 * metodos existem para os controllers conferirem PROPRIEDADE do recurso e
 * bloquearem IDOR (ex: um cidadao trocando o id na URL para ler chamados
 * de outra pessoa).
 */
public final class UsuarioAtual {

    private UsuarioAtual() {
    }

    /** Cidade do usuario logado, vinda do token JWT (setada no SecurityFilter). */
    public static String cidade() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return null;
        }
        Object details = authentication.getDetails();
        if (details instanceof String cidade && !cidade.isBlank()) {
            return cidade;
        }
        return null;
    }

    /** ID do cidadao autenticado, ou null se nao houver autenticacao valida. */
    public static Long id() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof Long id) {
            return id;
        }
        // Tolerancia: se um dia o principal voltar a ser String.
        if (principal instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * Compara nomes de cidade tolerando diferencas de digitacao e Unicode.
     * "Iporã do Oeste", "Iporá do Oeste" e "ipora do oeste" sao a mesma cidade.
     *
     * O isolamento de tenant nunca deve confiar na cidade enviada na query,
     * porque essa string vem do cliente e pode divergir do banco.
     */
    public static boolean mesmaCidade(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return normalizarCidade(a).equals(normalizarCidade(b));
    }

    private static String normalizarCidade(String cidade) {
        return Normalizer.normalize(cidade, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("\\s+", " ")
                .trim()
                .toLowerCase(Locale.ROOT);
    }

    /** Nome do perfil normalizado do usuario autenticado (ex: "SUPER_ADMIN"). */
    public static String perfil() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return null;
        }
        return authentication.getAuthorities().stream()
                .map(a -> a.getAuthority())
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .findFirst()
                .orElse(null);
    }

    public static boolean temPerfil(String perfilEsperado) {
        return perfilEsperado != null && perfilEsperado.equals(perfil());
    }

    public static boolean isEquipe() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_FUNCIONARIO")
                        || a.getAuthority().equals("ROLE_GESTOR_SETOR")
                        || a.getAuthority().equals("ROLE_VEREADOR")
                        || a.getAuthority().equals("ROLE_PREFEITO")
                        || a.getAuthority().equals("ROLE_SUPER_ADMIN"));
    }

    /**
     * Verdadeiro apenas se o id pedido pertence ao usuario autenticado
     * (ou a um membro da equipe, que pode consultar chamados de terceiros).
     */
    public static boolean podeAcessarRegistroDe(Long idProprietario) {
        if (idProprietario == null) {
            return false;
        }
        Long meuId = id();
        if (meuId != null && meuId.equals(idProprietario)) {
            return true;
        }
        return isEquipe();
    }
}
