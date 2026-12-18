package io.github.rovshandev.instantpay.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Calls {@link WebhookService#deliverDue()} every second.
 *
 * <p>Why a separate class: {@code @Transactional} works through a Spring proxy. If a method of WebhookService
 * called {@code this.deliverDue()}, the call would not pass the proxy, there would be no transaction,
 * and the "delivered" status would never be saved (the same webhook was sent again and again: a real bug
 * found in the end-to-end run). Calling it from another bean goes through the proxy.
 */
@Component
class WebhookScheduler {

    private static final Logger log = LoggerFactory.getLogger(WebhookScheduler.class);

    private final WebhookService webhooks;

    WebhookScheduler(WebhookService webhooks) {
        this.webhooks = webhooks;
    }

    @Scheduled(fixedDelayString = "${sandbox.webhooks.poll-interval:1s}")
    void deliver() {
        try {
            webhooks.deliverDue();
        } catch (RuntimeException e) {
            log.warn("Webhook delivery round failed", e);
        }
    }
}
