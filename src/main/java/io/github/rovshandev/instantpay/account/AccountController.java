package io.github.rovshandev.instantpay.account;

import io.github.rovshandev.instantpay.bank.BankRepository;
import io.github.rovshandev.instantpay.common.ApiException;
import io.github.rovshandev.instantpay.common.SandboxProperties;
import io.github.rovshandev.instantpay.payment.Payment;
import io.github.rovshandev.instantpay.payment.PaymentRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Alias lookup, statements, and creating test accounts. */
@RestController
public class AccountController {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AccountRepository accounts;
    private final AliasRepository aliases;
    private final PaymentRepository payments;
    private final BankRepository banks;
    private final ZoneId zone;

    public AccountController(AccountRepository accounts, AliasRepository aliases, PaymentRepository payments,
                             BankRepository banks, SandboxProperties properties) {
        this.banks = banks;
        this.accounts = accounts;
        this.aliases = aliases;
        this.payments = payments;
        this.zone = properties.zone();
    }

    /** What the payer sees before sending money: a masked name, never the IBAN. */
    public record AliasLookup(AliasType type, String value, String maskedName, String bankCode) {
    }

    public record AliasRequest(@NotNull AliasType type, @NotBlank String value) {
    }

    public record NewAccountRequest(
            @NotBlank @Pattern(regexp = "[A-Z]{4}") String bankCode,
            @NotBlank @Size(max = 100) String holderName,
            @NotNull Account.HolderType holderType,
            @NotNull @DecimalMin("0.00") BigDecimal balance,
            @Size(max = 28) String azqrMerchantId,
            List<@Valid AliasRequest> aliases) {
    }

    public record AccountView(String iban, String bankCode, String holderName, Account.HolderType holderType,
                              BigDecimal balance, String azqrMerchantId, String notifyUrl, List<String> aliases) {
    }

    public record NotificationRequest(@NotBlank @Pattern(regexp = "https?://.+") String url) {
    }

    /** The secret is shown only once, like an API key: the receiver stores it to check webhook signatures. */
    public record NotificationResponse(String iban, String url, String webhookSecret) {
    }

    public record StatementLine(UUID paymentId, Payment.Kind kind, String direction, BigDecimal amount, String reference,
                                String counterpartyBank, Instant completedAt) {
    }

    @GetMapping("/api/v1/aliases/{type}/{value}")
    @Transactional(readOnly = true)
    public AliasLookup lookup(@PathVariable AliasType type, @PathVariable String value) {
        String normalized = type.normalize(value);
        Alias alias = aliases.findByTypeAndValue(type, normalized)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ALIAS_NOT_FOUND", "Alias not registered"));
        return new AliasLookup(type, normalized, mask(alias.getAccount().getHolderName()), alias.getAccount().getBankCode());
    }

    /** "Aysel Məmmədova" -> "Aysel M.", "Kafe Ləzzət MMC" -> "Kafe L. M." */
    static String mask(String name) {
        String[] parts = name.strip().split("\\s+");
        StringBuilder masked = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            masked.append(' ').append(parts[i].charAt(0)).append('.');
        }
        return masked.toString();
    }

    @GetMapping("/api/v1/accounts/{iban}")
    @Transactional(readOnly = true)
    public AccountView account(@PathVariable String iban) {
        return view(accounts.findByIban(iban).orElseThrow(() -> ApiException.notFound("Account " + iban)));
    }

    /** Completed payments of one account in a date range (Baku time). Used for reconciliation. */
    @GetMapping("/api/v1/accounts/{iban}/transactions")
    @Transactional(readOnly = true)
    public List<StatementLine> transactions(@PathVariable String iban,
                                            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Account account = accounts.findByIban(iban).orElseThrow(() -> ApiException.notFound("Account " + iban));
        Instant start = from.atStartOfDay(zone).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(zone).toInstant();
        return payments.completedForAccount(account.getId(), start, end).stream()
                .map(p -> {
                    boolean incoming = p.getCreditorAccountId().equals(account.getId());
                    return new StatementLine(p.getId(), p.getKind(), incoming ? "CREDIT" : "DEBIT", p.getAmount(),
                            p.getReference(), incoming ? p.getDebtorBank() : p.getCreditorBank(), p.getCompletedAt());
                })
                .toList();
    }

    @PostMapping("/api/v1/sandbox/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public AccountView create(@Valid @RequestBody NewAccountRequest request) {
        if (!banks.existsById(request.bankCode())) {
            throw ApiException.invalid("UNKNOWN_BANK", "Unknown bank code " + request.bankCode());
        }
        String iban = "AZ00" + request.bankCode() + String.format("%020d", RANDOM.nextLong(100_000_000_000_000_000L));
        if (request.azqrMerchantId() != null && accounts.findByAzqrMerchantId(request.azqrMerchantId()).isPresent()) {
            throw ApiException.conflict("DUPLICATE_MERCHANT_ID", "AZQR merchant id is already used");
        }
        Account account = accounts.save(new Account(request.bankCode(), iban, request.holderName().strip(),
                request.holderType(), request.balance().setScale(2), request.azqrMerchantId()));
        if (request.aliases() != null) {
            for (AliasRequest alias : request.aliases()) {
                String value = alias.type().normalize(alias.value());
                if (aliases.existsByTypeAndValue(alias.type(), value)) {
                    throw ApiException.conflict("DUPLICATE_ALIAS", alias.type() + " " + value + " is already registered");
                }
                aliases.save(new Alias(alias.type(), value, account));
            }
        }
        return view(account);
    }

    /** Registers the URL for webhooks about this account and returns a new signing secret. */
    @PutMapping("/api/v1/sandbox/accounts/{iban}/notification")
    @Transactional
    public NotificationResponse notification(@PathVariable String iban, @Valid @RequestBody NotificationRequest request) {
        Account account = accounts.findByIban(iban).orElseThrow(() -> ApiException.notFound("Account " + iban));
        byte[] secret = new byte[24];
        RANDOM.nextBytes(secret);
        String hex = HexFormat.of().formatHex(secret);
        account.setNotification(request.url(), hex);
        return new NotificationResponse(iban, request.url(), hex);
    }

    private AccountView view(Account account) {
        List<String> names = aliases.findByAccountId(account.getId()).stream()
                .map(a -> a.getType() + ":" + a.getValue())
                .toList();
        return new AccountView(account.getIban(), account.getBankCode(), account.getHolderName(), account.getHolderType(),
                account.getBalance(), account.getAzqrMerchantId(), account.getNotifyUrl(), names);
    }
}
