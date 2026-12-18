package io.github.rovshandev.instantpay.settlement;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@RestController
public class SettlementController {

    private final SettlementService settlement;

    SettlementController(SettlementService settlement) {
        this.settlement = settlement;
    }

    public record PositionView(String bankCode, BigDecimal sent, BigDecimal received, BigDecimal net) {
    }

    public record SessionView(Long id, LocalDate businessDate, int sequence, Instant cutoff, int paymentCount,
                              BigDecimal grossAmount, List<PositionView> positions) {

        static SessionView of(SettlementService.Result r) {
            SettlementSession s = r.session();
            return new SessionView(s.getId(), s.getBusinessDate(), s.getSequence(), s.getCutoff(), s.getPaymentCount(),
                    s.getGrossAmount(), r.positions().stream()
                    .map(p -> new PositionView(p.getBankCode(), p.getSent(), p.getReceived(), p.getNet()))
                    .toList());
        }
    }

    @GetMapping("/api/v1/settlement-sessions/{id}")
    SessionView get(@PathVariable Long id) {
        return SessionView.of(settlement.get(id));
    }

    @GetMapping("/api/v1/settlement-sessions")
    List<SessionView> ofDate(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return settlement.ofDate(date).stream().map(s -> SessionView.of(settlement.get(s.getId()))).toList();
    }

    /** Runs a session now, without waiting for the next scheduled time. */
    @PostMapping("/api/v1/sandbox/settlement-sessions")
    @ResponseStatus(HttpStatus.CREATED)
    SessionView runNow() {
        return SessionView.of(settlement.run());
    }
}
