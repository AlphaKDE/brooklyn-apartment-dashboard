package dev.alphakde.aptdash.service;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Fetches NYC building records (HPD, 311) for listings in the background, after they are saved.
 * One worker; asking again while it runs makes it go round once more when it finishes.
 */
@Service
public class BuildingCheckService {
    private static final Logger log = LoggerFactory.getLogger(BuildingCheckService.class);

    private final IngestService ingest;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "building-checks");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean again = new AtomicBoolean();
    private volatile int remaining;

    public BuildingCheckService(IngestService ingest) {
        this.ingest = ingest;
    }

    /** Starts a pass over listings missing a building record; returns at once. */
    public void checkSoon() {
        again.set(true);
        if (running.compareAndSet(false, true)) worker.execute(this::drain);
    }

    public boolean running() {
        return running.get();
    }

    /** Listings left in the current pass. */
    public int remaining() {
        return running.get() ? remaining : 0;
    }

    private void drain() {
        try {
            while (again.getAndSet(false)) {
                var ids = ingest.needingBuildingCheck();
                var crimeIds = ingest.needingCrimeCheck();
                remaining = ids.size() + crimeIds.size();
                // Crime first: one quick lookup per spot, versus a slow weekly refresh of building records.
                int ok = 0;
                for (Long id : crimeIds) {
                    if (Thread.currentThread().isInterrupted()) return;
                    try {
                        if (ingest.checkCrime(id)) ok++;
                    } catch (RuntimeException e) {
                        log.debug("Crime check for listing {} failed: {}", id, e.getMessage());
                    }
                    remaining--;
                }
                if (!crimeIds.isEmpty()) log.info("Nearby crime: {} of {} checked", ok, crimeIds.size());
                ok = 0;
                for (Long id : ids) {
                    if (Thread.currentThread().isInterrupted()) return;
                    try {
                        if (ingest.checkBuilding(id)) ok++;
                    } catch (RuntimeException e) {
                        log.debug("Building check for listing {} failed: {}", id, e.getMessage());
                    }
                    remaining--;
                }
                if (!ids.isEmpty()) log.info("Building records: {} of {} checked", ok, ids.size());
            }
        } finally {
            running.set(false);
            if (again.get() && running.compareAndSet(false, true)) worker.execute(this::drain); // asked during the last moment
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
