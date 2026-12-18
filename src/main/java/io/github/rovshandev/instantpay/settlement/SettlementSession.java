package io.github.rovshandev.instantpay.settlement;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** One settlement run: every unsettled interbank payment up to the cut-off, turned into one net amount per bank. */
@Entity
@Table(name = "settlement_sessions")
public class SettlementSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private LocalDate businessDate;

    /** 1st, 2nd, ... session of the day. */
    private int sequence;

    private Instant cutoff;

    private int paymentCount;

    private BigDecimal grossAmount;

    private Instant createdAt;

    protected SettlementSession() {
        // for JPA
    }

    SettlementSession(LocalDate businessDate, int sequence, Instant cutoff, Instant createdAt) {
        this.businessDate = businessDate;
        this.sequence = sequence;
        this.cutoff = cutoff;
        this.createdAt = createdAt;
        this.paymentCount = 0;
        this.grossAmount = BigDecimal.ZERO;
    }

    void totals(int paymentCount, BigDecimal grossAmount) {
        this.paymentCount = paymentCount;
        this.grossAmount = grossAmount;
    }

    public Long getId() {
        return id;
    }

    public LocalDate getBusinessDate() {
        return businessDate;
    }

    public int getSequence() {
        return sequence;
    }

    public Instant getCutoff() {
        return cutoff;
    }

    public int getPaymentCount() {
        return paymentCount;
    }

    public BigDecimal getGrossAmount() {
        return grossAmount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
