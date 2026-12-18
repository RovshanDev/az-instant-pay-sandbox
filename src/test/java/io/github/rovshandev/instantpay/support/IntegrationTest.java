package io.github.rovshandev.instantpay.support;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Whole application + real PostgreSQL (Testcontainers). Schedules are off in the "test" profile;
 * tests run settlement and webhook delivery themselves, so nothing happens at a random moment.
 */
@SpringBootTest
@ActiveProfiles("test")
public abstract class IntegrationTest {

    protected static final String API_KEY = "demo-key";

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    protected WebApplicationContext context;

    @Autowired
    protected JsonMapper json;

    protected MockMvc mvc;

    @BeforeEach
    void setUpMockMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean(io.github.rovshandev.instantpay.common.ApiKeyFilter.class))
                .build();
    }

    /** Creates a fresh account so every test starts with known balances. */
    protected String newAccount(String bank, String balance, Map<String, String> aliases) throws Exception {
        return newAccount(bank, balance, aliases, null);
    }

    protected String newAccount(String bank, String balance, Map<String, String> aliases, String azqrMerchantId)
            throws Exception {
        List<Map<String, String>> aliasList = aliases.entrySet().stream()
                .map(e -> Map.of("type", e.getKey(), "value", e.getValue()))
                .toList();
        Map<String, Object> body = new java.util.HashMap<>(Map.of(
                "bankCode", bank,
                "holderName", "Test Holder " + UUID.randomUUID().toString().substring(0, 4),
                "holderType", "PERSON",
                "balance", new BigDecimal(balance),
                "aliases", aliasList));
        if (azqrMerchantId != null) {
            body.put("azqrMerchantId", azqrMerchantId);
        }
        String response = mvc.perform(post("/api/v1/sandbox/accounts").header("X-Api-Key", API_KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.iban");
    }

    protected static String randomPhone() {
        return "+99450" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
    }

    protected ResultActions transfer(String key, String debtorIban, Map<String, Object> creditor, String amount,
                                     String reference) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>(Map.of(
                "debtorIban", debtorIban, "creditor", creditor, "amount", new BigDecimal(amount)));
        if (reference != null) {
            body.put("reference", reference);
        }
        return mvc.perform(post("/api/v1/payments").header("X-Api-Key", API_KEY).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    protected ResultActions transferToIban(String debtorIban, String creditorIban, String amount) throws Exception {
        return transfer(UUID.randomUUID().toString(), debtorIban, Map.of("iban", creditorIban), amount, null);
    }

    protected static String read(ResultActions result, String path) throws Exception {
        return String.valueOf((Object) JsonPath.read(result.andReturn().getResponse().getContentAsString(), path));
    }
}
