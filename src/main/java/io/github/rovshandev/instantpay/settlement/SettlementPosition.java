package io.github.rovshandev.instantpay.settlement;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/** One bank's result in one session. Positive net: the bank receives money; negative: it pays. */
@Entity
@Table(name = "settlement_positions")
public class SettlementPosition {

    @Embeddable
    public record Key(@Column(name = "session_id") Long sessionId, @Column(name = "bank_code") String bankCode) {
    }

    @EmbeddedId
    private Key key;

    private BigDecimal sent;

    private BigDecimal received;

    private BigDecimal net;

    protected SettlementPosition() {
        // for JPA
    }

    SettlementPosition(Long sessionId, String bankCode, BigDecimal sent, BigDecimal received) {
        this.key = new Key(sessionId, bankCode);
        this.sent = sent;
        this.received = received;
        this.net = received.subtract(sent);
    }

    public String getBankCode() {
        return key.bankCode();
    }

    public BigDecimal getSent() {
        return sent;
    }

    public BigDecimal getReceived() {
        return received;
    }

    public BigDecimal getNet() {
        return net;
    }
}
