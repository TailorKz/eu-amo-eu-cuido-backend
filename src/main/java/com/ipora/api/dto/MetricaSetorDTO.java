package com.ipora.api.dto;

/**
 * Contagem de solicitacoes agrupada por setor e status para o relatorio de
 * metricas do painel. Usada apenas como saida do endpoint de metricas por
 * setor; nunca entra como entrada do usuario.
 */
public record MetricaSetorDTO(
        String setor,
        long total,
        long pendentes,
        long emAndamento,
        long resolvidas
) {
}
