package io.github.rovshandev.instantpay.settlement;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

interface SettlementPositionRepository extends JpaRepository<SettlementPosition, SettlementPosition.Key> {

    @Query("select p from SettlementPosition p where p.key.sessionId = :sessionId order by p.key.bankCode")
    List<SettlementPosition> ofSession(@Param("sessionId") Long sessionId);
}
