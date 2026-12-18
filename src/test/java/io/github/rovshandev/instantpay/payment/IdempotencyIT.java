package io.github.rovshandev.instantpay.payment;

import io.github.rovshandev.instantpay.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IdempotencyIT extends IntegrationTest {

    @Test
    void retryWithTheSameKeyReturnsTheFirstAnswerAndMovesMoneyOnce() throws Exception {
        String payer = newAccount("ALFA", "100.00", Map.of());
        String payee = newAccount("BETA", "0.00", Map.of());
        String key = UUID.randomUUID().toString();

        String firstId = read(transfer(key, payer, Map.of("iban", payee), "30.00", "ORD-1")
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "false")), "$.id");
        String secondId = read(transfer(key, payer, Map.of("iban", payee), "30.00", "ORD-1")
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true")), "$.id");

        assertThat(secondId).isEqualTo(firstId);
        mvc.perform(get("/api/v1/accounts/" + payer).header("X-Api-Key", API_KEY))
                .andExpect(jsonPath("$.balance").value(70.00));
    }

    @Test
    void theSameKeyWithADifferentBodyIsRefused() throws Exception {
        String payer = newAccount("ALFA", "100.00", Map.of());
        String payee = newAccount("BETA", "0.00", Map.of());
        String key = UUID.randomUUID().toString();

        transfer(key, payer, Map.of("iban", payee), "30.00", null).andExpect(status().isCreated());
        transfer(key, payer, Map.of("iban", payee), "31.00", null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void tenIdenticalRequestsAtTheSameMomentCreateOnePayment() throws Exception {
        String payer = newAccount("ALFA", "100.00", Map.of());
        String payee = newAccount("BETA", "0.00", Map.of());
        String key = UUID.randomUUID().toString();
        CountDownLatch start = new CountDownLatch(1);

        List<String> ids = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return read(transfer(key, payer, Map.of("iban", payee), "10.00", null)
                            .andExpect(status().isCreated()), "$.id");
                }));
            }
            start.countDown();
            for (Future<String> future : futures) {
                ids.add(future.get());
            }
        }

        assertThat(ids).hasSize(10).containsOnly(ids.getFirst());
        mvc.perform(get("/api/v1/accounts/" + payer).header("X-Api-Key", API_KEY))
                .andExpect(jsonPath("$.balance").value(90.00));
    }

    @Test
    void missingKeyOrApiKeyIsRefused() throws Exception {
        mvc.perform(post("/api/v1/payments").header("X-Api-Key", API_KEY).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"debtorIban\":\"x\",\"creditor\":{\"iban\":\"y\"},\"amount\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_HEADER"));
        mvc.perform(get("/api/v1/aliases/PHONE/+994551112233")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/aliases/PHONE/+994551112233").header("X-Api-Key", "wrong"))
                .andExpect(status().isUnauthorized());
    }
}
