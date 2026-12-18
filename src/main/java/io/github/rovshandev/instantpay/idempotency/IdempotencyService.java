package io.github.rovshandev.instantpay.idempotency;

import io.github.rovshandev.instantpay.common.ApiException;
import jakarta.persistence.EntityManager;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Makes "create payment" safe to retry. The network can fail after the sandbox has already made the payment;
 * the client cannot know, so it sends the same request again with the same Idempotency-Key.
 * The second request must not create a second payment: it gets the first answer back.
 *
 * <p>How it works, all in ONE database transaction:
 * <ol>
 *   <li>is there a record for (client, key)? then return its stored answer</li>
 *   <li>otherwise do the work (create the payment)</li>
 *   <li>insert the record with the answer</li>
 * </ol>
 * If two identical requests arrive at the same moment, both do step 2, but only one can insert in step 3
 * (primary key). The other gets a unique-key error, its whole transaction is rolled back (its payment too),
 * and it returns the winner's stored answer. So there is exactly one payment.
 */
@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository records;
    private final TransactionTemplate transactions;
    private final JsonMapper json;
    private final Clock clock;
    private final EntityManager entityManager;

    public IdempotencyService(IdempotencyRecordRepository records, PlatformTransactionManager transactionManager,
                              JsonMapper json, Clock clock, EntityManager entityManager) {
        this.entityManager = entityManager;
        this.records = records;
        this.transactions = new TransactionTemplate(transactionManager);
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param status   HTTP status of a fresh answer
     * @param body     JSON body
     * @param replayed true if this is the stored answer of an earlier request
     */
    public record Result(int status, String body, boolean replayed) {
    }

    public <T> Result execute(String clientId, String idempotencyKey, Object request, HttpStatus successStatus,
                              Supplier<T> work) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
            throw ApiException.invalid("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key must have 1-100 characters");
        }
        IdempotencyRecord.Key key = new IdempotencyRecord.Key(clientId, idempotencyKey);
        String hash = hash(json.writeValueAsString(request));
        try {
            return transactions.execute(tx -> {
                IdempotencyRecord existing = records.findById(key).orElse(null);
                if (existing != null) {
                    return replay(existing, hash);
                }
                String body = json.writeValueAsString(work.get());
                // persist = always INSERT. (save() would do merge, which turns into an UPDATE of the winner's row.)
                entityManager.persist(new IdempotencyRecord(key, hash, successStatus.value(), body, clock.instant()));
                entityManager.flush();
                return new Result(successStatus.value(), body, false);
            });
        } catch (DataIntegrityViolationException | ConstraintViolationException raceLost) {
            IdempotencyRecord winner = transactions.execute(tx -> records.findById(key).orElseThrow(() -> raceLost));
            return replay(winner, hash);
        }
    }

    /** The same key with a different body is a client bug: refuse it instead of guessing. */
    private static Result replay(IdempotencyRecord record, String hash) {
        if (!record.getRequestHash().equals(hash)) {
            throw ApiException.invalid("IDEMPOTENCY_KEY_REUSED",
                    "This Idempotency-Key was already used with a different request body");
        }
        return new Result(record.getResponseStatus(), record.getResponseBody(), true);
    }

    private static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
