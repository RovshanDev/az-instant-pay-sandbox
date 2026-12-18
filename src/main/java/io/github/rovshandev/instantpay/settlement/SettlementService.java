package io.github.rovshandev.instantpay.settlement;

import io.github.rovshandev.instantpay.common.ApiException;
import io.github.rovshandev.instantpay.common.SandboxProperties;
import io.github.rovshandev.instantpay.payment.Payment;
import io.github.rovshandev.instantpay.payment.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Multilateral netting. During the day banks pay each other many times; at a session only one number
 * per bank moves on the central bank's accounts:
 *
 * <pre>
 *   ALFA → BETA 10,  BETA → ALFA 4,  BETA → GAMA 6
 *   ALFA: received 4,  sent 10  → net  -6 (pays 6)
 *   BETA: received 10, sent 10  → net   0
 *   GAMA: received 6,  sent 0   → net  +6 (gets 6)
 *   sum of all nets = 0 (money only moves between banks)
 * </pre>
 * Instead of three transfers there are two, and BETA moves nothing at all.
 */
@Service
public class SettlementService {

    private final SettlementSessionRepository sessions;
    private final SettlementPositionRepository positions;
    private final PaymentRepository payments;
    private final Clock clock;
    private final ZoneId zone;

    SettlementService(SettlementSessionRepository sessions, SettlementPositionRepository positions,
                      PaymentRepository payments, Clock clock, SandboxProperties properties) {
        this.sessions = sessions;
        this.positions = positions;
        this.payments = payments;
        this.clock = clock;
        this.zone = properties.zone();
    }

    public record Result(SettlementSession session, List<SettlementPosition> positions) {
    }

    /** Runs a session now: every unsettled interbank payment completed until this moment is included. */
    @Transactional
    public Result run() {
        Instant cutoff = clock.instant();
        LocalDate date = cutoff.atZone(zone).toLocalDate();
        SettlementSession session = sessions.saveAndFlush(
                new SettlementSession(date, sessions.lastSequence(date) + 1, cutoff, clock.instant()));

        payments.assignToSession(session.getId(), cutoff);
        List<Payment> included = payments.findBySettlementSessionId(session.getId());

        Map<String, BigDecimal> sent = new TreeMap<>();
        Map<String, BigDecimal> received = new TreeMap<>();
        BigDecimal gross = BigDecimal.ZERO;
        for (Payment p : included) {
            sent.merge(p.getDebtorBank(), p.getAmount(), BigDecimal::add);
            received.merge(p.getCreditorBank(), p.getAmount(), BigDecimal::add);
            gross = gross.add(p.getAmount());
        }

        Set<String> banks = new TreeSet<>(sent.keySet());
        banks.addAll(received.keySet());
        List<SettlementPosition> result = banks.stream()
                .map(bank -> new SettlementPosition(session.getId(), bank,
                        sent.getOrDefault(bank, BigDecimal.ZERO), received.getOrDefault(bank, BigDecimal.ZERO)))
                .toList();

        BigDecimal total = result.stream().map(SettlementPosition::getNet).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.signum() != 0) {
            throw new IllegalStateException("Net positions must add up to zero, got " + total);
        }
        positions.saveAll(result);
        session.totals(included.size(), gross);
        return new Result(session, result);
    }

    @Transactional(readOnly = true)
    public Result get(Long id) {
        SettlementSession session = sessions.findById(id).orElseThrow(() -> ApiException.notFound("Settlement session " + id));
        return new Result(session, positions.ofSession(id));
    }

    @Transactional(readOnly = true)
    public List<SettlementSession> ofDate(LocalDate date) {
        return sessions.findByBusinessDateOrderBySequence(date);
    }
}
