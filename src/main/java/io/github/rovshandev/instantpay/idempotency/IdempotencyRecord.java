package io.github.rovshandev.instantpay.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

/** The first answer to a request with a given Idempotency-Key. Later requests with the same key get this answer back. */
@Entity
@Table(name = "idempotency_records")
public class IdempotencyRecord {

    /** Two columns together are the primary key: one client's keys never clash with another client's keys. */
    @Embeddable
    public record Key(@Column(name = "client_id") String clientId,
                      @Column(name = "idempotency_key") String idempotencyKey) {
    }

    @EmbeddedId
    private Key key;

    private String requestHash;

    private int responseStatus;

    private String responseBody;

    private Instant createdAt;

    protected IdempotencyRecord() {
        // for JPA
    }

    IdempotencyRecord(Key key, String requestHash, int responseStatus, String responseBody, Instant createdAt) {
        this.key = key;
        this.requestHash = requestHash;
        this.responseStatus = responseStatus;
        this.responseBody = responseBody;
        this.createdAt = createdAt;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public int getResponseStatus() {
        return responseStatus;
    }

    public String getResponseBody() {
        return responseBody;
    }
}
