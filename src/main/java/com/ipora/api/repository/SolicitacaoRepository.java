package com.ipora.api.repository;

import com.ipora.api.domain.Solicitacao;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface SolicitacaoRepository extends JpaRepository<Solicitacao, Long> {

    List<Solicitacao> findByCidadaoIdOrderByDataCriacaoDesc(Long cidadaoId);

    // Busca todas as solicitacoes de uma cidade (usada pelo Admin e para as metricas "TOTAIS")
    List<Solicitacao> findByCidadaoCidadeOrderByDataCriacaoDesc(String cidade);

    // Busca as solicitacoes de um setor especificado, restrito a cidade!
    List<Solicitacao> findByCategoriaInAndCidadaoCidadeOrderByDataCriacaoDesc(java.util.List<String> categorias, String cidade);

    // Busca para o Vereador (Apenas status especificos daquela cidade)
    List<Solicitacao> findByCidadaoCidadeAndStatusInOrderByDataCriacaoDesc(String cidade, java.util.List<String> status);

    // Conta quantas solicitacoes uma cidade especifica teve dentro de um periodo
    Long countByCidadaoCidadeAndDataCriacaoBetween(String cidade, java.time.LocalDateTime inicio, java.time.LocalDateTime fim);

    // CONSULTAS MATEMATICAS PARA METRICAS (Contagens)
    long countByCidadaoCidadeAndStatus(String cidade, String status);
    long countByCidadaoCidadeAndDataCriacaoAfter(String cidade, java.time.LocalDateTime data);
    long countByCidadaoCidade(String cidade);

    // BUSCA PARA AS METRICAS COM FILTRO (Listagem detalhada)
    List<Solicitacao> findByCidadaoCidadeAndDataCriacaoAfterOrderByDataCriacaoDesc(String cidade, java.time.LocalDateTime data);

    // -------------------------------------------------------------------------
    // RELATORIOS DO PAINEL
    // -------------------------------------------------------------------------
    // Os filtros opcionais usam string vazia em vez de null: com null o
    // Hibernate pode nao conseguir deduzir o tipo do parametro e falha ao
    // criar o bean. Vazio e sempre String, entao a query sobe sem ambiguidade.
    // O limite vem do Pageable e e aplicado no banco, para nunca derrubar a
    // memoria da API.
    @Query("""
            SELECT s FROM Solicitacao s
            WHERE s.cidadao.cidade = :cidade
              AND ('' = :setor OR s.categoria = :setor)
              AND ('' = :status OR s.status = :status)
              AND s.dataCriacao >= :de
              AND s.dataCriacao <= :ate
            ORDER BY s.dataCriacao DESC
            """)
    List<Solicitacao> relatorioLista(
            @Param("cidade") String cidade,
            @Param("setor") String setor,
            @Param("status") String status,
            @Param("de") java.time.LocalDateTime de,
            @Param("ate") java.time.LocalDateTime ate,
            Pageable paginacao);

    /** Total do periodo, usado para avisar na tela quando o limite cortou linhas. */
    @Query("""
            SELECT COUNT(s) FROM Solicitacao s
            WHERE s.cidadao.cidade = :cidade
              AND ('' = :setor OR s.categoria = :setor)
              AND s.dataCriacao >= :de
              AND s.dataCriacao <= :ate
            """)
    long relatorioContagemPeriodo(
            @Param("cidade") String cidade,
            @Param("setor") String setor,
            @Param("de") java.time.LocalDateTime de,
            @Param("ate") java.time.LocalDateTime ate);

    @Query("""
            SELECT COUNT(s) FROM Solicitacao s
            WHERE s.cidadao.cidade = :cidade
              AND ('' = :setor OR s.categoria = :setor)
              AND s.status = :status
              AND s.dataCriacao >= :de
              AND s.dataCriacao <= :ate
            """)
    long relatorioContagemPorStatus(
            @Param("cidade") String cidade,
            @Param("setor") String setor,
            @Param("status") String status,
            @Param("de") java.time.LocalDateTime de,
            @Param("ate") java.time.LocalDateTime ate);

    /**
     * Contagens agrupadas por setor (categoria) e status dentro do periodo.
     *
     * O resultado vem sempre ordenado pelo total descrescente, entao o setor
     * com mais chamados aparece primeiro no PDF. As colunas de status usam
     * SUM sobre CASE para resolver tudo em uma unica ida ao banco.
     */
    @Query("""
            SELECT s.categoria,
                   COUNT(s),
                   SUM(CASE WHEN s.status = 'PENDENTE' THEN 1 ELSE 0 END),
                   SUM(CASE WHEN s.status = 'EM_ANDAMENTO' THEN 1 ELSE 0 END),
                   SUM(CASE WHEN s.status = 'RESOLVIDO' THEN 1 ELSE 0 END)
            FROM Solicitacao s
            WHERE s.cidadao.cidade = :cidade
              AND s.dataCriacao >= :de
              AND s.dataCriacao <= :ate
            GROUP BY s.categoria
            ORDER BY COUNT(s) DESC
            """)
    List<Object[]> metricasPorSetor(
            @Param("cidade") String cidade,
            @Param("de") java.time.LocalDateTime de,
            @Param("ate") java.time.LocalDateTime ate);
}
