package io.github.rovshandev.instantpay.payment;

import io.github.rovshandev.instantpay.account.AliasType;
import io.github.rovshandev.instantpay.common.ApiKeyFilter;
import io.github.rovshandev.instantpay.idempotency.IdempotencyService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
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
import java.util.UUID;

/**
 * Buttons that only a sandbox has: they play the role of the payer's bank app,
 * so a developer can test the whole flow without a real phone and a real bank.
 */
@RestController
@RequestMapping("/api/v1/sandbox")
public class SandboxController {

    private final PaymentService payments;
    private final IdempotencyService idempotency;

    public SandboxController(PaymentService payments, IdempotencyService idempotency) {
        this.payments = payments;
        this.idempotency = idempotency;
    }

    public record QrPaymentRequest(@NotBlank String debtorIban, @NotBlank String qrPayload, @Positive BigDecimal amount) {
    }

    /** What the payer sees after opening the bank app. Used by the page /bank.html. */
    @GetMapping("/payers/{type}/{value}")
    PaymentService.PayerView payer(@PathVariable AliasType type, @PathVariable String value) {
        return payments.payer(type, value);
    }

    @PostMapping("/payment-requests/{id}/approve")
    PaymentView approve(@PathVariable UUID id) {
        return PaymentView.of(payments.approve(id));
    }

    @PostMapping("/payment-requests/{id}/decline")
    PaymentView decline(@PathVariable UUID id) {
        return PaymentView.of(payments.decline(id));
    }

    /** The payer scanned an AZQR code in their bank app and pressed "Pay". */
    @PostMapping("/qr-payments")
    ResponseEntity<String> payQr(@RequestAttribute(ApiKeyFilter.CLIENT_ATTRIBUTE) String clientId,
                                 @RequestHeader("Idempotency-Key") String idempotencyKey,
                                 @Valid @RequestBody QrPaymentRequest request) {
        return PaymentController.respond(idempotency.execute(clientId, idempotencyKey, request, HttpStatus.CREATED,
                () -> PaymentView.of(payments.payQr(clientId, request.debtorIban(), request.qrPayload(), request.amount()))));
    }
}
