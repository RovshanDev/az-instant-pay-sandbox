package io.github.rovshandev.instantpay.account;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByIban(String iban);

    Optional<Account> findByAzqrMerchantId(String azqrMerchantId);

    /**
     * Locks the rows of both accounts, always in the same order (by id).
     * Without a fixed order, A→B and B→A at the same moment could each hold one row and wait
     * for the other forever (deadlock).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id in :ids order by a.id")
    List<Account> lockInOrder(@Param("ids") Collection<Long> ids);

    /**
     * Takes money only if there is enough: the check and the change are one SQL statement,
     * so two payments at the same moment cannot both spend the same money.
     *
     * @return 1 if the money was taken, 0 if the balance was too low
     */
    @Modifying
    @Query("update Account a set a.balance = a.balance - :amount where a.id = :id and a.balance >= :amount")
    int debit(@Param("id") Long id, @Param("amount") BigDecimal amount);

    @Modifying
    @Query("update Account a set a.balance = a.balance + :amount where a.id = :id")
    int credit(@Param("id") Long id, @Param("amount") BigDecimal amount);
}
