package io.github.rovshandev.instantpay.payment;

/** Why the system refused a payment. These are results, not errors: the payment exists with status REJECTED. */
public enum RejectReason {
    INSUFFICIENT_FUNDS,
    AMOUNT_LIMIT_EXCEEDED,
    DEBIT_LIMIT_EXCEEDED,
    PAYER_DECLINED,
    EXPIRED,
    QR_EXPIRED,
    BANK_UNAVAILABLE
}
