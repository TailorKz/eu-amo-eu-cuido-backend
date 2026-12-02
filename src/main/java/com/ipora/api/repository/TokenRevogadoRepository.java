package com.ipora.api.repository;

import com.ipora.api.domain.TokenRevogado;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TokenRevogadoRepository extends JpaRepository<TokenRevogado, Long> {

    Optional<TokenRevogado> findByTokenHash(String tokenHash);
}
