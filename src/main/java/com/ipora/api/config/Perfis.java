package com.ipora.api.config;

/**
 * Expressoes de autorizacao reutilizaveis.
 *
 * REGRA DE OURO (compatibilidade com o app ja publicado):
 * o backend so pode ser deployado depois. Por isso o bloco acima destravar
 * endpoints que o app em producao NUNCA chama, e o bloco abaixo so restringe
 * telas que o app so abre para perfil de equipe. Nenhuma alteracao aqui pode
 * devoluir 403 para um cidadao usando fluxo legitimo.
 *
 * Os perfis sao lidos de SecurityFilter.authorityDe(), que ja remove acentos
 * e normaliza para MAIUSCULAS. Por isso "CIDADÃO" vira ROLE_CIDADAO e
 * "FUNCIONARIO" vira ROLE_FUNCIONARIO, sem depender do valor gravado no banco.
 */
public final class Perfis {

    private Perfis() {
    }

    public static final String PERFIL_CIDADAO = "CIDADAO";

    /**
     * Mesma normalizacao aplicada por SecurityFilter ao montar o ROLE.
     * O banco grava "CIDADÃO" (com til) no cadastro do app, mas a entidade tem
     * "CIDADAO" como padrao. Comparar direto sem normalizar faz o cidadao cair
     * no ramo errado.
     */
    public static String normalizar(String perfil) {
        if (perfil == null || perfil.isBlank()) {
            return PERFIL_CIDADAO;
        }
        String normalizado = java.text.Normalizer.normalize(perfil, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toUpperCase(java.util.Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");

        return normalizado.isBlank() ? PERFIL_CIDADAO : normalizado;
    }

    /** Equipe com acesso a gestao. CIDADAO e explicitamente excluido. */
    public static final String EQUIPE =
            "hasAnyRole('FUNCIONARIO','GESTOR_SETOR','VEREADOR','PREFEITO','SUPER_ADMIN')";

    /** Quem pode ver e responder chamados de terceiros. */
    public static final String GESTAO =
            "hasAnyRole('GESTOR_SETOR','VEREADOR','PREFEITO','SUPER_ADMIN')";

    /**
     * Quem pode gerar relatorios em PDF: gestor de setor, prefeitos e super
     * admin. Vereador e funcionario ficam de fora de proposito, porque nao
     * gerem relatorio da cidade. Um mesmo acesso pode ter varios perfis
     * (prefeitos, por exemplo), e aqui a liberacao e por perfil, nao por cargo.
     */
    public static final String RELATORIO =
            "hasAnyRole('GESTOR_SETOR','PREFEITO','SUPER_ADMIN')";

    public static final String SUPER_ADMIN = "hasRole('SUPER_ADMIN')";
}
