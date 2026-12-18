package io.github.rovshandev.instantpay.webhook;

import io.github.rovshandev.instantpay.support.IntegrationTest;
import io.github.rovshandev.instantpay.support.WebhookReceiver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regression test for a bug found in the end-to-end run: the scheduled delivery ran without a transaction,
 * so "DELIVERED" was never saved and the same webhook was sent every second.
 */
class WebhookSchedulerIT extends IntegrationTest {

    @Autowired
    WebhookScheduler scheduler;

    @Test
    void theScheduledRoundSavesTheResultSoAWebhookIsSentOnce() throws Exception {
        try (WebhookReceiver receiver = new WebhookReceiver()) {
            String payer = newAccount("ALFA", "10.00", Map.of());
            String shop = newAccount("GAMA", "0.00", Map.of());
            mvc.perform(put("/api/v1/sandbox/accounts/" + shop + "/notification").header("X-Api-Key", API_KEY)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"" + receiver.url() + "\"}"))
                    .andExpect(status().isOk());
            String id = read(transferToIban(payer, shop, "1.00"), "$.id");

            scheduler.deliver();
            scheduler.deliver();

            assertThat(receiver.received()).hasSize(1);
            mvc.perform(get("/api/v1/payments/" + id + "/webhooks").header("X-Api-Key", API_KEY))
                    .andExpect(jsonPath("$[0].status").value("DELIVERED"));
        }
    }
}
