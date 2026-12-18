package io.github.rovshandev.instantpay.settlement;

import io.github.rovshandev.instantpay.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SettlementIT extends IntegrationTest {

    @Autowired
    SettlementService settlement;

    @Test
    void multilateralNettingGivesOneNumberPerBankAndTheNumbersAddUpToZero() throws Exception {
        settlement.run();   // settle whatever earlier tests left

        String alfa = newAccount("ALFA", "100.00", Map.of());
        String beta = newAccount("BETA", "100.00", Map.of());
        String gama = newAccount("GAMA", "100.00", Map.of());
        String alfa2 = newAccount("ALFA", "0.00", Map.of());

        transferToIban(alfa, beta, "10.00");   // ALFA -> BETA 10
        transferToIban(beta, alfa, "4.00");    // BETA -> ALFA 4
        transferToIban(beta, gama, "6.00");    // BETA -> GAMA 6
        transferToIban(alfa, alfa2, "50.00");  // inside ALFA: not settled between banks
        transferToIban(gama, beta, "13.13");   // rejected (magic amount): not settled

        SettlementService.Result result = settlement.run();

        Map<String, BigDecimal> net = result.positions().stream()
                .collect(Collectors.toMap(SettlementPosition::getBankCode, SettlementPosition::getNet));
        assertThat(net).containsOnlyKeys("ALFA", "BETA", "GAMA");
        assertThat(net.get("ALFA")).isEqualByComparingTo("-6.00");
        assertThat(net.get("BETA")).isEqualByComparingTo("0.00");
        assertThat(net.get("GAMA")).isEqualByComparingTo("6.00");
        assertThat(net.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("0");
        assertThat(result.session().getPaymentCount()).isEqualTo(3);
        assertThat(result.session().getGrossAmount()).isEqualByComparingTo("20.00");

        // Already settled payments are never settled twice.
        assertThat(settlement.run().session().getPaymentCount()).isZero();

        mvc.perform(get("/api/v1/settlement-sessions/" + result.session().getId()).header("X-Api-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.positions.length()").value(3));
        mvc.perform(post("/api/v1/sandbox/settlement-sessions").header("X-Api-Key", API_KEY))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/settlement-sessions").header("X-Api-Key", API_KEY)
                        .param("date", result.session().getBusinessDate().toString()))
                .andExpect(status().isOk());
    }
}
