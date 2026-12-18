package io.github.rovshandev.instantpay.payment;

import io.github.rovshandev.instantpay.settlement.SettlementService;
import io.github.rovshandev.instantpay.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentRulesIT extends IntegrationTest {

    @Autowired
    SettlementService settlement;

    @Test
    void paysToAnAliasAfterNormalizingIt() throws Exception {
        String phone = randomPhone();
        String payer = newAccount("ALFA", "50.00", Map.of());
        newAccount("BETA", "0.00", Map.of("PHONE", phone));
        String spaced = phone.substring(0, 4) + " " + phone.substring(4, 6) + " " + phone.substring(6);

        transfer(UUID.randomUUID().toString(), payer, Map.of("aliasType", "PHONE", "aliasValue", spaced), "20.00", "dinner")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.creditorBank").value("BETA"));

        mvc.perform(get("/api/v1/aliases/PHONE/" + spaced).header("X-Api-Key", API_KEY))
                .andExpect(jsonPath("$.value").value(phone))
                .andExpect(jsonPath("$.maskedName").value(org.hamcrest.Matchers.matchesPattern("Test H\\. [0-9a-f]\\.")))
                .andExpect(jsonPath("$.iban").doesNotExist());
    }

    @Test
    void refusedPaymentsAreStoredWithAReason() throws Exception {
        String payer = newAccount("ALFA", "50.00", Map.of());
        String payee = newAccount("BETA", "0.00", Map.of());

        transferToIban(payer, payee, "50.01")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectReason").value("INSUFFICIENT_FUNDS"));

        String rich = newAccount("ALFA", "50000.00", Map.of());
        transferToIban(rich, payee, "40000.01").andExpect(jsonPath("$.rejectReason").value("AMOUNT_LIMIT_EXCEEDED"));

        // Magic amount from application.yml: the "bank" is down.
        transferToIban(payer, payee, "13.13").andExpect(jsonPath("$.rejectReason").value("BANK_UNAVAILABLE"));

        mvc.perform(get("/api/v1/accounts/" + payer).header("X-Api-Key", API_KEY))
                .andExpect(jsonPath("$.balance").value(50.00));
    }

    @Test
    void callerMistakesAreErrorsNotPayments() throws Exception {
        String payer = newAccount("ALFA", "50.00", Map.of());

        transfer(UUID.randomUUID().toString(), payer, Map.of("aliasType", "PHONE", "aliasValue", "+994500000000"), "1.00", null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ALIAS_NOT_FOUND"));
        transfer(UUID.randomUUID().toString(), payer, Map.of("aliasType", "PHONE", "aliasValue", "0501234567"), "1.00", null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_ALIAS"));
        transferToIban(payer, payer, "1.00").andExpect(jsonPath("$.code").value("SAME_ACCOUNT"));
        transferToIban(payer, "AZ00NONE00000000000000000000", "1.00").andExpect(status().isNotFound());
        transferToIban(payer, newAccount("BETA", "0", Map.of()), "1.001").andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
    }

    @Test
    void aBankCannotOweMoreThanItsDebitLimitUntilTheNextSettlement() throws Exception {
        settlement.run();   // start from a clean, settled state
        // DELT's debit limit is 20 000 AZN (V2__demo_data.sql).
        String payer = newAccount("DELT", "40000.00", Map.of());
        String payee = newAccount("ALFA", "0.00", Map.of());
        String sameBank = newAccount("DELT", "0.00", Map.of());

        transferToIban(payer, payee, "15000.00").andExpect(jsonPath("$.status").value("COMPLETED"));
        transferToIban(payer, payee, "5000.01").andExpect(jsonPath("$.rejectReason").value("DEBIT_LIMIT_EXCEEDED"));
        // Inside one bank there is no interbank debt, so the limit does not apply.
        transferToIban(payer, sameBank, "6000.00").andExpect(jsonPath("$.status").value("COMPLETED"));

        settlement.run();   // the debt is settled, the limit is free again
        transferToIban(payer, payee, "15000.00").andExpect(jsonPath("$.status").value("COMPLETED"));
    }
}
