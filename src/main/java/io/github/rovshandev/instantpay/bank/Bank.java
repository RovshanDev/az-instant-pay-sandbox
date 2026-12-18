package io.github.rovshandev.instantpay.bank;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/** A participant of the system. Payments between two banks are settled later, in a settlement session. */
@Entity
@Table(name = "banks")
public class Bank {

    @Id
    private String code;

    private String name;

    private BigDecimal debitLimit;

    protected Bank() {
        // for JPA
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getDebitLimit() {
        return debitLimit;
    }
}
