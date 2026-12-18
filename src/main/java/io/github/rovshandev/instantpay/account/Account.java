package io.github.rovshandev.instantpay.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A customer's account at a bank. The balance is changed only with atomic UPDATE statements
 * in {@link AccountRepository}, never by reading and writing it from Java.
 */
@Entity
@Table(name = "accounts")
public class Account {

    public enum HolderType {
        PERSON,
        BUSINESS
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String bankCode;

    private String iban;

    private String holderName;

    @Enumerated(EnumType.STRING)
    private HolderType holderType;

    private BigDecimal balance;

    /** Set for businesses that accept AZQR: the QR's Merchant ID points to this account. */
    private String azqrMerchantId;

    /** Where to send webhooks about money coming into this account. */
    private String notifyUrl;

    private String webhookSecret;

    @Column(insertable = false, updatable = false)
    private Instant createdAt;

    protected Account() {
        // for JPA
    }

    public Account(String bankCode, String iban, String holderName, HolderType holderType, BigDecimal balance,
                   String azqrMerchantId) {
        this.bankCode = bankCode;
        this.iban = iban;
        this.holderName = holderName;
        this.holderType = holderType;
        this.balance = balance;
        this.azqrMerchantId = azqrMerchantId;
    }

    public void setNotification(String url, String secret) {
        this.notifyUrl = url;
        this.webhookSecret = secret;
    }

    public Long getId() {
        return id;
    }

    public String getBankCode() {
        return bankCode;
    }

    public String getIban() {
        return iban;
    }

    public String getHolderName() {
        return holderName;
    }

    public HolderType getHolderType() {
        return holderType;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public String getAzqrMerchantId() {
        return azqrMerchantId;
    }

    public String getNotifyUrl() {
        return notifyUrl;
    }

    public String getWebhookSecret() {
        return webhookSecret;
    }
}
