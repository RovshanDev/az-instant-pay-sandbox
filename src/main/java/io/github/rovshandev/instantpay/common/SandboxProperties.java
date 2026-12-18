package io.github.rovshandev.instantpay.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;

/** The {@code sandbox:} section of application.yml. */
@ConfigurationProperties(prefix = "sandbox")
public record SandboxProperties(ZoneId zone, List<Client> clients, Limits limits, Settlement settlement,
                                Webhooks webhooks, List<Scenario> scenarios) {

    public SandboxProperties {
        clients = clients == null ? List.of() : List.copyOf(clients);
        scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
    }

    public record Client(String id, String apiKey) {
    }

    public record Limits(BigDecimal maxPayment, Duration requestTtl) {
    }

    public record Settlement(boolean enabled, List<String> crons) {
    }

    public record Webhooks(int maxAttempts, Duration timeout) {
    }

    /** A test rule: a payment of exactly {@code amount} is rejected or delayed on purpose. */
    public record Scenario(BigDecimal amount, Outcome outcome, String reason, Duration delay) {

        public enum Outcome {
            REJECT,
            DELAY
        }
    }
}
