package io.github.rovshandev.instantpay.webhook;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

    /**
     * FOR UPDATE SKIP LOCKED: if two copies of the sandbox run at once, each takes different rows,
     * and no webhook is sent twice by two workers.
     */
    @Query(value = """
            select * from webhook_deliveries
            where status = 'PENDING' and next_attempt_at <= :now
            order by created_at
            limit :batch
            for update skip locked
            """, nativeQuery = true)
    List<WebhookDelivery> lockDue(@Param("now") Instant now, @Param("batch") int batch);

    List<WebhookDelivery> findByPaymentIdOrderByCreatedAt(UUID paymentId);
}
