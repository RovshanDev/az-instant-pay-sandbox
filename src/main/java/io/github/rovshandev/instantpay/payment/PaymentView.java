package io.github.rovshandev.instantpay.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** The JSON shape of a payment in every response. */
public record PaymentView(UUID id, Payment.Kind kind, Payment.Status status, RejectReason rejectReason,
                          BigDecimal amount, String currency, String reference, String debtorBank,
                          String creditorBank, Instant createdAt, Instant expiresAt, Instant completedAt,
                          Long settlementSessionId) {

    public static PaymentView of(Payment p) {
        return new PaymentView(p.getId(), p.getKind(), p.getStatus(), p.getRejectReason(), p.getAmount(), "AZN",
                p.getReference(), p.getDebtorBank(), p.getCreditorBank(), p.getCreatedAt(), p.getExpiresAt(),
                p.getCompletedAt(), p.getSettlementSessionId());
    }
}
