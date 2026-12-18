package io.github.rovshandev.instantpay.payment;

import io.github.rovshandev.instantpay.account.AliasType;
import io.github.rovshandev.instantpay.common.ApiKeyFilter;
import io.github.rovshandev.instantpay.idempotency.IdempotencyService;
import io.github.rovshandev.instantpay.webhook.WebhookDelivery;
import io.github.rovshandev.instantpay.webhook.WebhookService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The API a bank or a business system calls. Every POST that creates money movement needs an Idempotency-Key. */
@RestController
@RequestMapping("/api/v1")
public class PaymentController {

    private final PaymentService payments;
    private final IdempotencyService idempotency;
    private final WebhookService webhooks;

    public PaymentController(PaymentService payments, IdempotencyService idempotency, WebhookService webhooks) {
        this.payments = payments;
        this.idempotency = idempotency;
        this.webhooks = webhooks;
    }

    public record PartyRequest(AliasType aliasType, String aliasValue, String iban) {

        PaymentService.Party toParty() {
            return new PaymentService.Party(aliasType, aliasValue, iban);
        }
    }

    public record TransferRequest(
            @NotBlank String debtorIban,
            @NotNull @Valid PartyRequest creditor,
            @NotNull @Positive BigDecimal amount,
            @Size(max = 35) String reference) {
    }

    public record PaymentRequestRequest(
            @NotBlank String creditorIban,
            @NotNull @Valid PartyRequest payer,
            @NotNull @Positive BigDecimal amount,
            @Size(max = 35) String reference) {
    }

    public record WebhookView(UUID id, String event, String url, WebhookDelivery.Status status, int attempts,
                              String lastError, Instant nextAttemptAt) {
    }

    /** Send money now to an alias or IBAN. */
    @PostMapping("/payments")
    ResponseEntity<String> transfer(@RequestAttribute(ApiKeyFilter.CLIENT_ATTRIBUTE) String clientId,
                                    @RequestHeader("Idempotency-Key") String idempotencyKey,
                                    @Valid @RequestBody TransferRequest request) {
        return respond(idempotency.execute(clientId, idempotencyKey, request, HttpStatus.CREATED,
                () -> PaymentView.of(payments.transfer(clientId, request.debtorIban(), request.creditor().toParty(),
                        request.amount(), request.reference()))));
    }

    /** Ask a payer to pay. The answer comes later in a webhook. */
    @PostMapping("/payment-requests")
    ResponseEntity<String> requestToPay(@RequestAttribute(ApiKeyFilter.CLIENT_ATTRIBUTE) String clientId,
                                        @RequestHeader("Idempotency-Key") String idempotencyKey,
                                        @Valid @RequestBody PaymentRequestRequest request) {
        return respond(idempotency.execute(clientId, idempotencyKey, request, HttpStatus.CREATED,
                () -> PaymentView.of(payments.requestToPay(clientId, request.creditorIban(), request.payer().toParty(),
                        request.amount(), request.reference()))));
    }

    @GetMapping("/payments/{id}")
    PaymentView get(@PathVariable UUID id) {
        return PaymentView.of(payments.get(id));
    }

    /** Which webhooks were sent for this payment, and did they arrive? Useful when debugging an integration. */
    @GetMapping("/payments/{id}/webhooks")
    List<WebhookView> webhooks(@PathVariable UUID id) {
        payments.get(id);
        return webhooks.ofPayment(id).stream()
                .map(d -> new WebhookView(d.getId(), d.getEvent(), d.getUrl(), d.getStatus(), d.getAttempts(),
                        d.getLastError(), d.getNextAttemptAt()))
                .toList();
    }

    static ResponseEntity<String> respond(IdempotencyService.Result result) {
        return ResponseEntity.status(result.status())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(result.body());
    }
}
