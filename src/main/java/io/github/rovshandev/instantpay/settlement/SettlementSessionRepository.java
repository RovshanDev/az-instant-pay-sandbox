package io.github.rovshandev.instantpay.settlement;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

interface SettlementSessionRepository extends JpaRepository<SettlementSession, Long> {

    List<SettlementSession> findByBusinessDateOrderBySequence(LocalDate businessDate);

    @Query("select coalesce(max(s.sequence), 0) from SettlementSession s where s.businessDate = :date")
    int lastSequence(@Param("date") LocalDate date);
}
