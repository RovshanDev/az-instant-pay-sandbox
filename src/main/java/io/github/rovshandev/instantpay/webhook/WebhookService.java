package io.github.rovshandev.instantpay.webhook;

import io.github.rovshandev.instantpay.account.Account;
import io.github.rovshandev.instantpay.account.AccountRepository;
import io.github.rovshandev.instantpay.common.SandboxProperties;
import io.github.rovshandev.instantpay.payment.Payment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Tells the receiving business about its payments.
 * {@link #enqueue} writes the webhook in the payment's transaction (outbox);
 * {@link #deliverDue} sends due webhooks every second and retries failures with backoff.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final WebhookDeliveryRepository deliveries;
    private final AccountRepository accounts;
    private final HttpClient http;
    private final JsonMapper json;
    private final Clock clock;
    private final SandboxProperties properties;

    public WebhookService(WebhookDeliveryRepository deliveries, AccountRepository accounts, HttpClient http,
                          JsonMapper json, Clock clock, SandboxProperties properties) {
        this.deliveries = deliveries;
        this.accounts = accounts;
        this.http = http;
        this.json = json;
        this.clock = clock;
        this.properties = properties;
    }

    /** What the business receives. */
    public record Event(UUID webhookId, String event, UUID paymentId, String kind, String status, String rejectReason,
                        BigDecimal amount, String currency, String reference, String creditorIban,
                        String debtorBank, Instant completedAt) {
    }

    /** Saves a webhook for the creditor's account, if the account has a notification URL. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(Payment payment) {
        Account creditor = accounts.findById(payment.getCreditorAccountId()).orElseThrow();
        if (creditor.getNotifyUrl() == null) {
            return;
        }
        String event = payment.getStatus() == Payment.Status.COMPLETED ? "payment.completed" : "payment.rejected";
        UUID webhookId = UUID.randomUUID();
        Event body = new Event(webhookId, event, payment.getId(), payment.getKind().name(), payment.getStatus().name(),
                payment.getRejectReason() == null ? null : payment.getRejectReason().name(), payment.getAmount(), "AZN",
                payment.getReference(), creditor.getIban(), payment.getDebtorBank(), payment.getCompletedAt());
        deliveries.save(new WebhookDelivery(webhookId, payment.getId(), creditor.getId(), creditor.getNotifyUrl(), event,
                json.writeValueAsString(body), clock.instant()));
    }

    @Scheduled(fixedDelayString = "${sandbox.webhooks.poll-interval:1s}")
    public void scheduledDelivery() {
        try {
            deliverDue();
        } catch (RuntimeException e) {
            log.warn("Webhook delivery round failed", e);
        }
    }

    /** Sends every webhook that is due. Returns how many were sent successfully. */
    @Transactional
    public int deliverDue() {
        Instant now = clock.instant();
        List<WebhookDelivery> due = deliveries.lockDue(now, 20);
        int delivered = 0;
        for (WebhookDelivery delivery : due) {
            if (send(delivery)) {
                delivered++;
            }
        }
        return delivered;
    }

    private boolean send(WebhookDelivery delivery) {
        Account account = accounts.findById(delivery.getAccountId()).orElseThrow();
        HttpRequest request = HttpRequest.newBuilder(URI.create(delivery.getUrl()))
                .timeout(properties.webhooks().timeout())
                .header("Content-Type", "application/json")
                .header("X-Webhook-Id", delivery.getId().toString())
                .header(Signature.HEADER, Signature.sign(account.getWebhookSecret(), delivery.getPayload()))
                .POST(HttpRequest.BodyPublishers.ofString(delivery.getPayload()))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 == 2) {
                delivery.delivered();
                return true;
            }
            delivery.failed("HTTP " + response.statusCode(), clock.instant(), properties.webhooks().maxAttempts());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            delivery.failed("interrupted", clock.instant(), properties.webhooks().maxAttempts());
        } catch (Exception e) {
            delivery.failed(e.getClass().getSimpleName() + ": " + e.getMessage(), clock.instant(),
                    properties.webhooks().maxAttempts());
        }
        return false;
    }

    @Transactional(readOnly = true)
    public List<WebhookDelivery> ofPayment(UUID paymentId) {
        return deliveries.findByPaymentIdOrderByCreatedAt(paymentId);
    }
}
