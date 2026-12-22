package io.github.rovshandev.instantpay.payment;

import io.github.rovshandev.azqr.Azqr;
import io.github.rovshandev.azqr.AzqrCode;
import io.github.rovshandev.azqr.AzqrException;
import io.github.rovshandev.instantpay.account.Account;
import io.github.rovshandev.instantpay.account.AccountRepository;
import io.github.rovshandev.instantpay.account.AliasRepository;
import io.github.rovshandev.instantpay.account.AliasType;
import io.github.rovshandev.instantpay.bank.Bank;
import io.github.rovshandev.instantpay.bank.BankRepository;
import io.github.rovshandev.instantpay.common.ApiException;
import io.github.rovshandev.instantpay.common.SandboxProperties;
import io.github.rovshandev.instantpay.webhook.WebhookService;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The heart of the sandbox: creates payments and moves money between accounts.
 *
 * <p>Order of checks in {@link #execute}, the same for every kind of payment:
 * test scenario → amount limit → bank's debit limit → payer's balance → move the money → webhook.
 */
@Service
public class PaymentService {

    private final PaymentRepository payments;
    private final AccountRepository accounts;
    private final AliasRepository aliases;
    private final BankRepository banks;
    private final WebhookService webhooks;
    private final SandboxProperties properties;
    private final Clock clock;

    public PaymentService(PaymentRepository payments, AccountRepository accounts, AliasRepository aliases,
                          BankRepository banks, WebhookService webhooks, SandboxProperties properties, Clock clock) {
        this.payments = payments;
        this.accounts = accounts;
        this.aliases = aliases;
        this.banks = banks;
        this.webhooks = webhooks;
        this.properties = properties;
        this.clock = clock;
    }

    /** "Pay to" — an alias or an IBAN. Exactly one of the two must be given. */
    public record Party(AliasType aliasType, String aliasValue, String iban) {
    }

    /** The payer's bank sends money now. */
    @Transactional
    public Payment transfer(String clientId, String debtorIban, Party creditor, BigDecimal amount, String reference) {
        Account debtor = accountByIban(debtorIban);
        Account to = resolve(creditor);
        requireDifferent(debtor, to);
        Payment payment = payments.save(new Payment(clientId, Payment.Kind.TRANSFER, debtor.getId(), debtor.getBankCode(),
                to.getId(), to.getBankCode(), money(amount), reference, clock.instant(), null));
        execute(payment);
        return payment;
    }

    /** A business asks a payer (found by alias) to pay. The payer approves or declines in their bank app. */
    @Transactional
    public Payment requestToPay(String clientId, String creditorIban, Party payer, BigDecimal amount, String reference) {
        Account creditor = accountByIban(creditorIban);
        Account debtor = resolve(payer);
        requireDifferent(debtor, creditor);
        Instant now = clock.instant();
        return payments.save(new Payment(clientId, Payment.Kind.REQUEST, debtor.getId(), debtor.getBankCode(),
                creditor.getId(), creditor.getBankCode(), money(amount), reference, now,
                now.plus(properties.limits().requestTtl())));
    }

    /** Simulates the payer pressing "Approve" in their bank app. */
    @Transactional
    public Payment approve(UUID requestId) {
        Payment payment = pendingRequest(requestId);
        if (payment.isExpired(clock.instant())) {
            finishRejected(payment, RejectReason.EXPIRED);
        } else {
            execute(payment);
        }
        return payment;
    }

    /** Simulates the payer pressing "Decline". */
    @Transactional
    public Payment decline(UUID requestId) {
        Payment payment = pendingRequest(requestId);
        finishRejected(payment, RejectReason.PAYER_DECLINED);
        return payment;
    }

    /**
     * The payer's bank app scanned an AZQR code. The code is read with our az-qr library:
     * the Merchant ID inside it tells us which account gets the money.
     */
    @Transactional
    public Payment payQr(String clientId, String debtorIban, String qrPayload, BigDecimal typedAmount) {
        AzqrCode code;
        try {
            code = Azqr.parse(qrPayload);
        } catch (AzqrException e) {
            throw ApiException.invalid("INVALID_QR", e.getMessage());
        }
        Account debtor = accountByIban(debtorIban);
        Account creditor = accounts.findByAzqrMerchantId(code.merchantId())
                .orElseThrow(() -> ApiException.notFound("Merchant with AZQR id " + code.merchantId()));
        requireDifferent(debtor, creditor);

        BigDecimal amount = qrAmount(code, typedAmount);
        String reference = code.additionalData() == null ? null : code.additionalData().referenceNumber();
        Payment payment = payments.save(new Payment(clientId, Payment.Kind.QR, debtor.getId(), debtor.getBankCode(),
                creditor.getId(), creditor.getBankCode(), amount, reference, clock.instant(), null));

        LocalDateTime nowInBaku = LocalDateTime.now(clock.withZone(properties.zone()));
        if (code.expiresAt() != null && nowInBaku.isAfter(code.expiresAt())) {
            payment.reject(RejectReason.QR_EXPIRED, clock.instant());
        } else {
            execute(payment);
        }
        return payment;
    }

    /** One request as the payer sees it in the bank app. */
    public record Waiting(UUID id, String payee, BigDecimal amount, String reference, Instant expiresAt) {
    }

    public record PayerView(String iban, String holderName, String bankCode, BigDecimal balance, List<Waiting> requests) {
    }

    /** The payer's "home screen": balance and the requests waiting for an answer. */
    @Transactional(readOnly = true)
    public PayerView payer(AliasType type, String value) {
        Account account = resolve(new Party(type, value, null));
        List<Waiting> waiting = payments.waitingFor(account.getId(), clock.instant()).stream()
                .map(p -> new Waiting(p.getId(), accounts.findById(p.getCreditorAccountId()).orElseThrow().getHolderName(),
                        p.getAmount(), p.getReference(), p.getExpiresAt()))
                .toList();
        return new PayerView(account.getIban(), account.getHolderName(), account.getBankCode(), account.getBalance(), waiting);
    }

    @Transactional(readOnly = true)
    public Payment get(UUID id) {
        return payments.findById(id).orElseThrow(() -> ApiException.notFound("Payment " + id));
    }

    /** Requests nobody answered in time are closed every 30 seconds, and the business is told. */
    @Scheduled(fixedDelay = 30_000)
    @Transactional
    public void expireRequests() {
        for (UUID id : payments.expiredRequests(clock.instant())) {
            payments.lockById(id)
                    .filter(p -> p.getStatus() == Payment.Status.PENDING)
                    .ifPresent(p -> finishRejected(p, RejectReason.EXPIRED));
        }
    }

    private void execute(Payment payment) {
        Optional<SandboxProperties.Scenario> scenario = scenarioFor(payment.getAmount());
        if (scenario.isPresent() && scenario.get().outcome() == SandboxProperties.Scenario.Outcome.DELAY) {
            sleep(scenario.get());
        }
        RejectReason reason = scenario
                .filter(s -> s.outcome() == SandboxProperties.Scenario.Outcome.REJECT)
                .map(s -> RejectReason.valueOf(s.reason()))
                .orElseGet(() -> moveMoney(payment));
        if (reason == null) {
            payment.complete(clock.instant());
            webhooks.enqueue(payment);
        } else {
            finishRejected(payment, reason);
        }
    }

    /** Returns null when the money moved, or the reason why it could not. */
    private RejectReason moveMoney(Payment payment) {
        BigDecimal amount = payment.getAmount();
        if (amount.compareTo(properties.limits().maxPayment()) > 0) {
            return RejectReason.AMOUNT_LIMIT_EXCEEDED;
        }
        if (payment.isInterbank() && exceedsDebitLimit(payment.getDebtorBank(), amount)) {
            return RejectReason.DEBIT_LIMIT_EXCEEDED;
        }
        accounts.lockInOrder(List.of(payment.getDebtorAccountId(), payment.getCreditorAccountId()));
        if (accounts.debit(payment.getDebtorAccountId(), amount) == 0) {
            return RejectReason.INSUFFICIENT_FUNDS;
        }
        accounts.credit(payment.getCreditorAccountId(), amount);
        return null;
    }

    /**
     * Between settlement sessions a bank pays other banks "on credit". Its net position
     * (received - sent, not yet settled) may not go below minus its debit limit.
     * The bank row is locked, so two payments of one bank are checked one after the other.
     */
    private boolean exceedsDebitLimit(String bankCode, BigDecimal amount) {
        Bank bank = banks.lockByCode(bankCode).orElseThrow();
        BigDecimal net = payments.unsettledReceived(bankCode).subtract(payments.unsettledSent(bankCode));
        return net.subtract(amount).compareTo(bank.getDebitLimit().negate()) < 0;
    }

    private void finishRejected(Payment payment, RejectReason reason) {
        payment.reject(reason, clock.instant());
        if (payment.getKind() == Payment.Kind.REQUEST) {
            webhooks.enqueue(payment);
        }
    }

    private Payment pendingRequest(UUID id) {
        Payment payment = payments.lockById(id).orElseThrow(() -> ApiException.notFound("Payment " + id));
        if (payment.getKind() != Payment.Kind.REQUEST) {
            throw ApiException.invalid("NOT_A_REQUEST", "Only payment requests can be approved or declined");
        }
        if (payment.getStatus() != Payment.Status.PENDING) {
            throw ApiException.conflict("NOT_PENDING", "Payment request is already " + payment.getStatus());
        }
        return payment;
    }

    private Account resolve(Party party) {
        boolean hasAlias = party.aliasType() != null || party.aliasValue() != null;
        if (hasAlias == (party.iban() != null)) {
            throw ApiException.invalid("INVALID_PARTY", "Give either an alias (type and value) or an IBAN, not both");
        }
        if (party.iban() != null) {
            return accountByIban(party.iban());
        }
        if (party.aliasType() == null) {
            throw ApiException.invalid("INVALID_ALIAS", "Alias type is required");
        }
        String value = party.aliasType().normalize(party.aliasValue());
        return aliases.findByTypeAndValue(party.aliasType(), value)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ALIAS_NOT_FOUND",
                        "No account is registered for " + party.aliasType() + " " + value))
                .getAccount();
    }

    private Account accountByIban(String iban) {
        return accounts.findByIban(iban).orElseThrow(() -> ApiException.notFound("Account " + iban));
    }

    private static void requireDifferent(Account debtor, Account creditor) {
        if (debtor.getId().equals(creditor.getId())) {
            throw ApiException.invalid("SAME_ACCOUNT", "Payer and payee are the same account");
        }
    }

    private static BigDecimal qrAmount(AzqrCode code, BigDecimal typed) {
        if (code.amount() != null) {
            if (typed != null && typed.compareTo(code.amount()) != 0) {
                throw ApiException.invalid("AMOUNT_MISMATCH", "This QR code is for " + code.amount() + " AZN");
            }
            return code.amount();
        }
        if (typed == null) {
            throw ApiException.invalid("AMOUNT_REQUIRED", "This QR code has no amount: the payer must type it");
        }
        return money(typed);
    }

    private static BigDecimal money(BigDecimal amount) {
        if (amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw ApiException.invalid("INVALID_AMOUNT", "Amount must be positive with at most two decimals");
        }
        return amount.setScale(2, RoundingMode.UNNECESSARY);
    }

    private Optional<SandboxProperties.Scenario> scenarioFor(BigDecimal amount) {
        List<SandboxProperties.Scenario> scenarios = properties.scenarios();
        return scenarios.stream().filter(s -> s.amount().compareTo(amount) == 0).findFirst();
    }

    private static void sleep(SandboxProperties.Scenario scenario) {
        try {
            Thread.sleep(scenario.delay());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
