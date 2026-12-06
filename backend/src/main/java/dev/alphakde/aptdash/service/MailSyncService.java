package dev.alphakde.aptdash.service;

import jakarta.mail.MessagingException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Pulls alert emails into the listings table, by hand (Data sources tab) or on a schedule:
 * shortly after startup, then every {@code aptdash.gmail.auto-pull-interval} (default 1 hour).
 * One pull at a time; re-reading an email is harmless because listings are de-duplicated.
 */
@Service
public class MailSyncService {
    private static final Logger log = LoggerFactory.getLogger(MailSyncService.class);
    static final ZoneId NYC = ZoneId.of("America/New_York");
    /** First automatic pull after startup looks back this far. */
    static final int FIRST_LOOKBACK_DAYS = 14;

    public record Result(int found, int added, int updated) {}

    /**
     * runningSince is set while a pull is in progress (lastRun is the last one that finished).
     * buildingChecksLeft counts listings whose NYC building record is still being fetched in the background.
     */
    public record AutoPull(boolean enabled, long intervalMinutes, Instant lastRun, boolean lastOk, String lastMessage,
                           Instant nextRun, Instant runningSince, int buildingChecksLeft) {}

    private final MailImportService mail;
    private final IngestService ingest;
    private final BuildingCheckService buildingChecks;
    private final boolean enabled;
    private final Duration interval;
    private final ReentrantLock lock = new ReentrantLock();

    private volatile Instant runningSince;
    private volatile Instant lastRun;
    private volatile boolean lastOk;
    private volatile String lastMessage;
    private volatile LocalDate lastSuccessDay;

    public MailSyncService(MailImportService mail, IngestService ingest, BuildingCheckService buildingChecks,
                           @Value("${aptdash.gmail.auto-pull:true}") boolean enabled,
                           @Value("${aptdash.gmail.auto-pull-interval:PT1H}") Duration interval) {
        this.mail = mail;
        this.ingest = ingest;
        this.buildingChecks = buildingChecks;
        this.enabled = enabled;
        this.interval = interval;
    }

    public Result pull(LocalDate since) throws MessagingException {
        if (!lock.tryLock()) throw new IllegalStateException("A Gmail pull is already running; try again in a minute");
        runningSince = Instant.now();
        try {
            var found = mail.fetch(since);
            var c = ingest.ingest(found);
            var r = new Result(found.size(), c.added(), c.updated());
            record(true, r.found() + " found: " + r.added() + " new, " + r.updated() + " updated");
            lastSuccessDay = LocalDate.now(NYC);
            buildingChecks.checkSoon();
            return r;
        } catch (MessagingException | RuntimeException e) {
            record(false, e.getMessage());
            throw e;
        } finally {
            runningSince = null;
            lock.unlock();
        }
    }

    @Scheduled(initialDelayString = "${aptdash.gmail.auto-pull-initial-delay:PT30S}",
               fixedDelayString = "${aptdash.gmail.auto-pull-interval:PT1H}")
    public void autoPull() {
        if (!enabled || !mail.configured() || lock.isLocked()) return;
        try {
            Result r = pull(nextSince());
            log.info("Auto-pull: {} listings found, {} new, {} updated", r.found(), r.added(), r.updated());
        } catch (Exception e) {
            log.warn("Auto-pull failed: {}", e.getMessage());
        }
    }

    /** Two days of overlap with the last good pull, so nothing slips between runs. */
    LocalDate nextSince() {
        LocalDate today = LocalDate.now(NYC);
        return lastSuccessDay == null ? today.minusDays(FIRST_LOOKBACK_DAYS) : lastSuccessDay.minusDays(2);
    }

    public AutoPull status() {
        boolean on = enabled && mail.configured();
        Instant next = on && lastRun != null ? lastRun.plus(interval) : null;
        return new AutoPull(on, interval.toMinutes(), lastRun, lastOk, lastMessage, next, runningSince,
                buildingChecks.remaining());
    }

    private void record(boolean ok, String message) {
        lastRun = Instant.now();
        lastOk = ok;
        lastMessage = message == null ? null : message.length() > 160 ? message.substring(0, 160) + "…" : message;
    }
}
