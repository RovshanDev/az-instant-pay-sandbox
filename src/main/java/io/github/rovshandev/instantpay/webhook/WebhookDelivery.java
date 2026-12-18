package io.github.rovshandev.instantpay.webhook;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * One webhook to send ("outbox" row). It is saved in the same database transaction as the payment,
 * so a payment can never complete without its webhook being recorded, even if the app crashes right after.
 */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery {

    public enum Status {
        PENDING,
        DELIVERED,
        FAILED
    }

    @Id
    private UUID id;

    private UUID paymentId;

    private Long accountId;

    private String url;

    private String event;

    private String payload;

    @Enumerated(EnumType.STRING)
    private Status status;

    private int attempts;

    private String lastError;

    private Instant nextAttemptAt;

    private Instant createdAt;

    protected WebhookDelivery() {
        // for JPA
    }

    WebhookDelivery(UUID id, UUID paymentId, Long accountId, String url, String event, String payload, Instant now) {
        this.id = id;
        this.paymentId = paymentId;
        this.accountId = accountId;
        this.url = url;
        this.event = event;
        this.payload = payload;
        this.status = Status.PENDING;
        this.nextAttemptAt = now;
        this.createdAt = now;
    }

    void delivered() {
        attempts++;
        status = Status.DELIVERED;
        lastError = null;
    }

    /** Waits 2, 4, 8, 16 ... seconds between attempts (exponential backoff), then gives up. */
    void failed(String error, Instant now, int maxAttempts) {
        attempts++;
        lastError = error.length() > 300 ? error.substring(0, 300) : error;
        if (attempts >= maxAttempts) {
            status = Status.FAILED;
        } else {
            nextAttemptAt = now.plus(Duration.ofSeconds(1L << attempts));
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public Long getAccountId() {
        return accountId;
    }

    public String getUrl() {
        return url;
    }

    public String getEvent() {
        return event;
    }

    public String getPayload() {
        return payload;
    }

    public Status getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }
}
