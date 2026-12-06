package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class MailSyncServiceTest {
    private final MailImportService mail = mock(MailImportService.class);
    private final IngestService ingest = mock(IngestService.class);
    private final BuildingCheckService checks = mock(BuildingCheckService.class);

    @Test
    void firstPullLooksBackTwoWeeksThenOverlapsTheLastGoodPullByTwoDays() throws Exception {
        when(mail.configured()).thenReturn(true);
        when(mail.fetch(any())).thenReturn(List.of());
        when(ingest.ingest(any())).thenReturn(new IngestService.Counts(0, 0));
        var sync = new MailSyncService(mail, ingest, checks, true, Duration.ofHours(1));
        LocalDate today = LocalDate.now(MailSyncService.NYC);
        assertThat(sync.nextSince()).isEqualTo(today.minusDays(14));
        sync.autoPull();
        verify(mail).fetch(today.minusDays(14));
        assertThat(sync.nextSince()).isEqualTo(today.minusDays(2));
        assertThat(sync.status().lastOk()).isTrue();
        assertThat(sync.status().nextRun()).isNotNull();
        assertThat(sync.status().runningSince()).isNull();
        verify(checks).checkSoon(); // building records are fetched after the pull, not during it
    }

    @Test
    void reportsAPullInProgress() throws Exception {
        var started = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        when(mail.configured()).thenReturn(true);
        when(mail.fetch(any())).thenAnswer(inv -> {
            started.countDown();
            release.await();
            return List.of();
        });
        when(ingest.ingest(any())).thenReturn(new IngestService.Counts(0, 0));
        var sync = new MailSyncService(mail, ingest, checks, true, Duration.ofHours(1));
        Thread t = new Thread(sync::autoPull);
        t.start();
        started.await();
        assertThat(sync.status().runningSince()).isNotNull();
        assertThat(sync.status().lastRun()).isNull();
        assertThatThrownBy(() -> sync.pull(LocalDate.now())).hasMessageContaining("already running");
        release.countDown();
        t.join();
        assertThat(sync.status().runningSince()).isNull();
        assertThat(sync.status().lastOk()).isTrue();
    }

    @Test
    void skipsWhenDisabledOrGmailIsNotSetUp() throws Exception {
        when(mail.configured()).thenReturn(false);
        new MailSyncService(mail, ingest, checks, true, Duration.ofHours(1)).autoPull();
        when(mail.configured()).thenReturn(true);
        new MailSyncService(mail, ingest, checks, false, Duration.ofHours(1)).autoPull();
        verify(mail, never()).fetch(any());
    }

    @Test
    void recordsFailures() throws Exception {
        when(mail.fetch(any())).thenThrow(new jakarta.mail.AuthenticationFailedException("bad app password"));
        var sync = new MailSyncService(mail, ingest, checks, true, Duration.ofHours(1));
        assertThatThrownBy(() -> sync.pull(LocalDate.now())).hasMessageContaining("bad app password");
        assertThat(sync.status().lastOk()).isFalse();
        assertThat(sync.status().lastMessage()).isEqualTo("bad app password");
    }
}
