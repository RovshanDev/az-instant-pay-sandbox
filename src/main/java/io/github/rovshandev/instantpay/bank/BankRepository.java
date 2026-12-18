package io.github.rovshandev.instantpay.bank;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BankRepository extends JpaRepository<Bank, String> {

    /** Payments sent by one bank are checked against its debit limit one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Bank b where b.code = :code")
    Optional<Bank> lockByCode(@Param("code") String code);
}
