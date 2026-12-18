package io.github.rovshandev.instantpay.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Clock;

@Configuration
public class CommonConfig {

    /** A Clock bean lets tests decide what "now" is. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** Sends webhooks. One client for the whole app: it keeps connections open and is thread-safe. */
    @Bean
    HttpClient webhookHttpClient(SandboxProperties properties) {
        return HttpClient.newBuilder().connectTimeout(properties.webhooks().timeout()).build();
    }
}
