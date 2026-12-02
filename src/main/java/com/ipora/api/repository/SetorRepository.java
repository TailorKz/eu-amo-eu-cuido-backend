package com.ipora.api.repository;

import com.ipora.api.domain.Setor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface SetorRepository extends JpaRepository<Setor, Long> {

    /**
     * Ordem de exibicao dos setores: campo `ordem` primeiro, ID como desempate
     * estavel. NULLS LAST explicito porque setores ja gravados antes do campo
     * `ordem` existirem continuam com ordem nula e devem aparecer no fim,
     * preservando o comportamento do app publicado.
     */
    @Query("SELECT s FROM Setor s WHERE s.cidade = :cidade ORDER BY s.ordem ASC NULLS LAST, s.id ASC")
    List<Setor> findByCidadeOrdenado(@Param("cidade") String cidade);
}
