package io.github.rovshandev.instantpay.account;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AliasRepository extends JpaRepository<Alias, Long> {

    @EntityGraph(attributePaths = "account")
    Optional<Alias> findByTypeAndValue(AliasType type, String value);

    boolean existsByTypeAndValue(AliasType type, String value);

    List<Alias> findByAccountId(Long accountId);
}
