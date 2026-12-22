package io.github.rovshandev.instantpay.payment;

import com.jayway.jsonpath.JsonPath;
import io.github.rovshandev.azqr.Azqr;
import io.github.rovshandev.instantpay.support.IntegrationTest;
import io.github.rovshandev.instantpay.support.WebhookReceiver;
import io.github.rovshandev.instantpay.webhook.Signature;
import io.github.rovshandev.instantpay.webhook.WebhookService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RequestQrWebhookIT extends IntegrationTest {

    @Autowired
    WebhookService webhooks;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void requestToPayApprovedByThePayerSendsASignedWebhook() throws Exception {
        try (WebhookReceiver receiver = new WebhookReceiver()) {
            String phone = randomPhone();
            newAccount("ALFA", "100.00", Map.of("PHONE", phone));
            String shop = newAccount("GAMA", "0.00", Map.of());
            String secret = registerWebhook(shop, receiver.url());

            String id = read(requestToPay(shop, phone, "12.40", "ORD-AB12").andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.expiresAt").exists()), "$.id");
            assertThat(webhooks.deliverDue()).isZero();

            mvc.perform(post("/api/v1/sandbox/payment-requests/" + id + "/approve").header("X-Api-Key", API_KEY))
                    .andExpect(jsonPath("$.status").value("COMPLETED"));
            mvc.perform(post("/api/v1/sandbox/payment-requests/" + id + "/approve").header("X-Api-Key", API_KEY))
                    .andExpect(status().isConflict());

            assertThat(webhooks.deliverDue()).isEqualTo(1);
            WebhookReceiver.Received hook = receiver.received().getFirst();
            assertThat(hook.signature()).isEqualTo(Signature.sign(secret, hook.body()));
            assertThat((String) JsonPath.read(hook.body(), "$.event")).isEqualTo("payment.completed");
            assertThat((String) JsonPath.read(hook.body(), "$.reference")).isEqualTo("ORD-AB12");
            assertThat((String) JsonPath.read(hook.body(), "$.paymentId")).isEqualTo(id);
            assertThat((String) JsonPath.read(hook.body(), "$.webhookId")).isEqualTo(hook.webhookId());
        }
    }

    @Test
    void declinedAndExpiredRequestsAreReportedToo() throws Exception {
        try (WebhookReceiver receiver = new WebhookReceiver()) {
            String phone = randomPhone();
            newAccount("ALFA", "100.00", Map.of("PHONE", phone));
            String shop = newAccount("GAMA", "0.00", Map.of());
            registerWebhook(shop, receiver.url());

            String declined = read(requestToPay(shop, phone, "5.00", "ORD-1"), "$.id");
            mvc.perform(post("/api/v1/sandbox/payment-requests/" + declined + "/decline").header("X-Api-Key", API_KEY))
                    .andExpect(jsonPath("$.rejectReason").value("PAYER_DECLINED"));

            String late = read(requestToPay(shop, phone, "6.00", "ORD-2"), "$.id");
            jdbc.update("update payments set expires_at = now() - interval '1 minute' where id = ?::uuid", late);
            mvc.perform(post("/api/v1/sandbox/payment-requests/" + late + "/approve").header("X-Api-Key", API_KEY))
                    .andExpect(jsonPath("$.rejectReason").value("EXPIRED"));

            assertThat(webhooks.deliverDue()).isEqualTo(2);
            assertThat(receiver.received()).extracting(r -> (String) JsonPath.read(r.body(), "$.event"))
                    .containsOnly("payment.rejected");
        }
    }

    @Test
    void thePayerSeesOnlyOwnWaitingRequests() throws Exception {
        String phone = randomPhone();
        String otherPhone = randomPhone();
        newAccount("ALFA", "40.00", Map.of("PHONE", phone));
        newAccount("BETA", "40.00", Map.of("PHONE", otherPhone));
        String shop = newAccount("GAMA", "0.00", Map.of());
        String answered = read(requestToPay(shop, phone, "1.00", "ORD-A"), "$.id");
        String waiting = read(requestToPay(shop, phone, "2.00", "ORD-B"), "$.id");
        String late = read(requestToPay(shop, phone, "3.00", "ORD-C"), "$.id");
        mvc.perform(post("/api/v1/sandbox/payment-requests/" + answered + "/approve").header("X-Api-Key", API_KEY));
        jdbc.update("update payments set expires_at = now() - interval '1 minute' where id = ?::uuid", late);

        mvc.perform(get("/api/v1/sandbox/payers/PHONE/" + phone).header("X-Api-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(39.00))
                .andExpect(jsonPath("$.requests.length()").value(1))
                .andExpect(jsonPath("$.requests[0].id").value(waiting));
        mvc.perform(get("/api/v1/sandbox/payers/PHONE/" + otherPhone).header("X-Api-Key", API_KEY))
                .andExpect(jsonPath("$.requests.length()").value(0));
        mvc.perform(get("/api/v1/sandbox/payers/PHONE/" + phone)).andExpect(status().isUnauthorized());
        mvc.perform(get("/bank.html")).andExpect(status().isOk());
    }

    @Test
    void failedWebhooksAreRetriedWithBackoff() throws Exception {
        try (WebhookReceiver receiver = new WebhookReceiver()) {
            String payer = newAccount("ALFA", "100.00", Map.of());
            String shop = newAccount("GAMA", "0.00", Map.of());
            registerWebhook(shop, receiver.url());
            receiver.answerWith(500, 503);

            String id = read(transferToIban(payer, shop, "3.00"), "$.id");
            webhooks.deliverDue();
            mvc.perform(get("/api/v1/payments/" + id + "/webhooks").header("X-Api-Key", API_KEY))
                    .andExpect(jsonPath("$[0].status").value("PENDING"))
                    .andExpect(jsonPath("$[0].attempts").value(1))
                    .andExpect(jsonPath("$[0].lastError").value("HTTP 500"));

            assertThat(webhooks.deliverDue()).as("not due yet: backoff").isZero();
            for (int i = 0; i < 2; i++) {
                jdbc.update("update webhook_deliveries set next_attempt_at = now() where payment_id = ?::uuid", id);
                webhooks.deliverDue();
            }
            mvc.perform(get("/api/v1/payments/" + id + "/webhooks").header("X-Api-Key", API_KEY))
                    .andExpect(jsonPath("$[0].status").value("DELIVERED"))
                    .andExpect(jsonPath("$[0].attempts").value(3));
            assertThat(receiver.received()).hasSize(3)
                    .extracting(WebhookReceiver.Received::webhookId).containsOnly(receiver.received().getFirst().webhookId());
        }
    }

    @Test
    void azqrCodeIsPaidByThePayersBank() throws Exception {
        String merchantId = String.valueOf(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L));
        String payer = newAccount("ALFA", "100.00", Map.of());
        String shop = newAccount("GAMA", "0.00", Map.of(), merchantId);
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Baku"));

        String dynamic = Azqr.dynamicCode().merchantId(merchantId).mcc("5812").merchantName("Kafe Lezzet")
                .merchantCity("Baku").amount(new BigDecimal("11.00")).referenceNumber("ORD-QR1")
                .createdAt(now).expiresAt(now.plusMinutes(15)).build().toPayload();
        payQr(payer, dynamic, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("QR"))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.amount").value(11.00))
                .andExpect(jsonPath("$.reference").value("ORD-QR1"));
        payQr(payer, dynamic, "12.00").andExpect(jsonPath("$.code").value("AMOUNT_MISMATCH"));

        String expired = Azqr.dynamicCode().merchantId(merchantId).mcc("5812").merchantName("Kafe Lezzet")
                .merchantCity("Baku").amount(new BigDecimal("2.00"))
                .createdAt(now.minusMinutes(30)).expiresAt(now.minusMinutes(15)).build().toPayload();
        payQr(payer, expired, null).andExpect(jsonPath("$.rejectReason").value("QR_EXPIRED"));

        String sticker = Azqr.staticCode().merchantId(merchantId).mcc("5812").merchantName("Kafe Lezzet")
                .merchantCity("Baku").build().toPayload();
        payQr(payer, sticker, null).andExpect(jsonPath("$.code").value("AMOUNT_REQUIRED"));
        payQr(payer, sticker, "4.50").andExpect(jsonPath("$.status").value("COMPLETED"));

        payQr(payer, dynamic.replace("ORD-QR1", "ORD-QR2"), null).andExpect(jsonPath("$.code").value("INVALID_QR"));

        mvc.perform(get("/api/v1/accounts/" + shop).header("X-Api-Key", API_KEY))
                .andExpect(jsonPath("$.balance").value(15.50));
    }

    private String registerWebhook(String iban, String url) throws Exception {
        return read(mvc.perform(put("/api/v1/sandbox/accounts/" + iban + "/notification").header("X-Api-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"" + url + "\"}"))
                .andExpect(status().isOk()), "$.webhookSecret");
    }

    private ResultActions requestToPay(String creditorIban, String phone, String amount, String reference)
            throws Exception {
        Map<String, Object> body = Map.of("creditorIban", creditorIban,
                "payer", Map.of("aliasType", "PHONE", "aliasValue", phone),
                "amount", new BigDecimal(amount), "reference", reference);
        return mvc.perform(post("/api/v1/payment-requests").header("X-Api-Key", API_KEY)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions payQr(String debtorIban, String payload, String amount) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>(Map.of("debtorIban", debtorIban, "qrPayload", payload));
        if (amount != null) {
            body.put("amount", new BigDecimal(amount));
        }
        return mvc.perform(post("/api/v1/sandbox/qr-payments").header("X-Api-Key", API_KEY)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
}
