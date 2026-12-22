package io.github.rovshandev.instantpay.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> lockById(@Param("id") UUID id);

    /** Money this bank has sent to other banks since the last settlement session. */
    @Query("""
            select coalesce(sum(p.amount), 0) from Payment p
            where p.status = io.github.rovshandev.instantpay.payment.Payment.Status.COMPLETED
              and p.settlementSessionId is null and p.debtorBank = :bank and p.creditorBank <> :bank
            """)
    BigDecimal unsettledSent(@Param("bank") String bank);

    /** Money this bank has received from other banks since the last settlement session. */
    @Query("""
            select coalesce(sum(p.amount), 0) from Payment p
            where p.status = io.github.rovshandev.instantpay.payment.Payment.Status.COMPLETED
              and p.settlementSessionId is null and p.creditorBank = :bank and p.debtorBank <> :bank
            """)
    BigDecimal unsettledReceived(@Param("bank") String bank);

    /** Requests waiting for this payer's answer, newest first. */
    @Query("""
            select p from Payment p
            where p.kind = io.github.rovshandev.instantpay.payment.Payment.Kind.REQUEST
              and p.status = io.github.rovshandev.instantpay.payment.Payment.Status.PENDING
              and p.debtorAccountId = :accountId and p.expiresAt > :now
            order by p.createdAt desc
            """)
    List<Payment> waitingFor(@Param("accountId") Long accountId, @Param("now") Instant now);

    /** Completed payments into or out of one account, for its statement. */
    @Query("""
            select p from Payment p
            where p.status = io.github.rovshandev.instantpay.payment.Payment.Status.COMPLETED
              and (p.debtorAccountId = :accountId or p.creditorAccountId = :accountId)
              and p.completedAt >= :from and p.completedAt < :to
            order by p.completedAt
            """)
    List<Payment> completedForAccount(@Param("accountId") Long accountId, @Param("from") Instant from,
                                      @Param("to") Instant to);

    @Query("""
            select p.id from Payment p
            where p.status = io.github.rovshandev.instantpay.payment.Payment.Status.PENDING
              and p.expiresAt is not null and p.expiresAt < :now
            """)
    List<UUID> expiredRequests(@Param("now") Instant now);

    /** Puts every completed, not yet settled interbank payment up to the cut-off into the session. */
    @Modifying(flushAutomatically = true)
    @Query("""
            update Payment p set p.settlementSessionId = :sessionId
            where p.status = io.github.rovshandev.instantpay.payment.Payment.Status.COMPLETED
              and p.settlementSessionId is null and p.debtorBank <> p.creditorBank and p.completedAt <= :cutoff
            """)
    int assignToSession(@Param("sessionId") Long sessionId, @Param("cutoff") Instant cutoff);

    List<Payment> findBySettlementSessionId(Long sessionId);
}
