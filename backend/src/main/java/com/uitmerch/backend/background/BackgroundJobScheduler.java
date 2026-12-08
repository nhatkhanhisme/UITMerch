package com.uitmerch.backend.background;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.delivery.enabled", havingValue = "true", matchIfMissing = true)
public class BackgroundJobScheduler {
    private final BackgroundJobDispatcher dispatcher;
    private final BackgroundJobClaimService claims;
    @Scheduled(fixedDelayString = "${app.delivery.poll-interval-ms:1000}")
    public void dispatch() { dispatcher.dispatchNext(); }
    /**
     * Hourly and once at startup: the instance can be asleep at any fixed hour (the free plan stops it when idle), and
     * a daily 03:00 job then never ran, which left 104 DEAD jobs in production for two months.
     */
    @Scheduled(cron = "0 0 * * * *")
    @EventListener(ApplicationReadyEvent.class)
    public void cleanup() { claims.cleanup(); }
}
