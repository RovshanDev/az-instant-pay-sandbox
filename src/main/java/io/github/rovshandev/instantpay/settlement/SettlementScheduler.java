package io.github.rovshandev.instantpay.settlement;

import io.github.rovshandev.instantpay.common.SandboxProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;

/**
 * Registers one scheduled task per cron line in application.yml.
 * The crons are read in Baku time, so "09:30" means 09:30 in Azerbaijan whatever the server's time zone is.
 */
@Configuration
class SettlementScheduler implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(SettlementScheduler.class);

    private final SettlementService settlement;
    private final SandboxProperties properties;

    SettlementScheduler(SettlementService settlement, SandboxProperties properties) {
        this.settlement = settlement;
        this.properties = properties;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (!properties.settlement().enabled()) {
            return;
        }
        for (String cron : properties.settlement().crons()) {
            Runnable session = () -> {
                SettlementService.Result result = settlement.run();
                log.info("Settlement session {} of {}: {} payments, {} AZN", result.session().getSequence(),
                        result.session().getBusinessDate(), result.session().getPaymentCount(),
                        result.session().getGrossAmount());
            };
            registrar.addCronTask(new CronTask(session, new CronTrigger(cron, properties.zone())));
            log.info("Settlement session scheduled: {} ({})", cron, properties.zone());
        }
    }
}
