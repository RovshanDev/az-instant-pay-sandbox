package io.github.rovshandev.instantpay.payment;

import io.github.rovshandev.instantpay.common.ApiException;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One payment.
 * <ul>
 *   <li>TRANSFER: the payer's bank sends money to an alias or IBAN (classic AniPay transfer).</li>
 *   <li>REQUEST: a business asks a payer to pay (request to pay); it waits for the payer's approval.</li>
 *   <li>QR: the payer's bank pays an AZQR code.</li>
 * </ul>
 * A payment ends as COMPLETED or REJECTED; a final payment never changes again.
 */
@Entity
@Table(name = "payments")
public class Payment {

    public enum Kind {
        TRANSFER,
        REQUEST,
        QR
    }

    public enum Status {
        PENDING,
        COMPLETED,
        REJECTED
    }

    @Id
    private UUID id;

    private String clientId;

    @Enumerated(EnumType.STRING)
    private Kind kind;

    @Enumerated(EnumType.STRING)
    private Status status;

    @Enumerated(EnumType.STRING)
    private RejectReason rejectReason;

    private Long debtorAccountId;
    private String debtorBank;
    private Long creditorAccountId;
    private String creditorBank;

    private BigDecimal amount;

    /** Free text from the business, for example an order number. Comes back in the webhook. */
    private String reference;

    private Instant createdAt;
    private Instant expiresAt;
    private Instant completedAt;

    private Long settlementSessionId;

    protected Payment() {
        // for JPA
    }

    public Payment(String clientId, Kind kind, Long debtorAccountId, String debtorBank, Long creditorAccountId,
                   String creditorBank, BigDecimal amount, String reference, Instant createdAt, Instant expiresAt) {
        this.id = UUID.randomUUID();
        this.clientId = clientId;
        this.kind = kind;
        this.status = Status.PENDING;
        this.debtorAccountId = debtorAccountId;
        this.debtorBank = debtorBank;
        this.creditorAccountId = creditorAccountId;
        this.creditorBank = creditorBank;
        this.amount = amount;
        this.reference = reference;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    void complete(Instant when) {
        requirePending();
        status = Status.COMPLETED;
        completedAt = when;
    }

    void reject(RejectReason reason, Instant when) {
        requirePending();
        status = Status.REJECTED;
        rejectReason = reason;
        completedAt = when;
    }

    boolean isExpired(Instant now) {
        return expiresAt != null && now.isAfter(expiresAt);
    }

    /** Payments inside one bank never go through settlement: only interbank ones do. */
    public boolean isInterbank() {
        return !creditorBank.equals(debtorBank);
    }

    private void requirePending() {
        if (status != Status.PENDING) {
            throw ApiException.conflict("NOT_PENDING", "Payment " + id + " is already " + status);
        }
    }

    public UUID getId() {
        return id;
    }

    public String getClientId() {
        return clientId;
    }

    public Kind getKind() {
        return kind;
    }

    public Status getStatus() {
        return status;
    }

    public RejectReason getRejectReason() {
        return rejectReason;
    }

    public Long getDebtorAccountId() {
        return debtorAccountId;
    }

    public String getDebtorBank() {
        return debtorBank;
    }

    public Long getCreditorAccountId() {
        return creditorAccountId;
    }

    public String getCreditorBank() {
        return creditorBank;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getReference() {
        return reference;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public Long getSettlementSessionId() {
        return settlementSessionId;
    }
}
