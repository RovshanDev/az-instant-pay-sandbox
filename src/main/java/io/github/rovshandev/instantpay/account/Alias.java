package io.github.rovshandev.instantpay.account;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "aliases")
public class Alias {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    private AliasType type;

    private String value;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id")
    private Account account;

    protected Alias() {
        // for JPA
    }

    public Alias(AliasType type, String value, Account account) {
        this.type = type;
        this.value = value;
        this.account = account;
    }

    public AliasType getType() {
        return type;
    }

    public String getValue() {
        return value;
    }

    public Account getAccount() {
        return account;
    }
}
