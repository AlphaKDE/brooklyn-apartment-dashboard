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

    @Test
    void firstPullLooksBackTwoWeeksThenOverlapsTheLastGoodPullByTwoDays() throws Exception {
        when(mail.configured()).thenReturn(true);
        when(mail.fetch(any())).thenReturn(List.of());
        when(ingest.ingest(any())).thenReturn(new IngestService.Counts(0, 0));
        var sync = new MailSyncService(mail, ingest, true, Duration.ofHours(1));
        LocalDate today = LocalDate.now(MailSyncService.NYC);
        assertThat(sync.nextSince()).isEqualTo(today.minusDays(14));
        sync.autoPull();
        verify(mail).fetch(today.minusDays(14));
        assertThat(sync.nextSince()).isEqualTo(today.minusDays(2));
        assertThat(sync.status().lastOk()).isTrue();
        assertThat(sync.status().nextRun()).isNotNull();
    }

    @Test
    void skipsWhenDisabledOrGmailIsNotSetUp() throws Exception {
        when(mail.configured()).thenReturn(false);
        new MailSyncService(mail, ingest, true, Duration.ofHours(1)).autoPull();
        when(mail.configured()).thenReturn(true);
        new MailSyncService(mail, ingest, false, Duration.ofHours(1)).autoPull();
        verify(mail, never()).fetch(any());
    }

    @Test
    void recordsFailures() throws Exception {
        when(mail.fetch(any())).thenThrow(new jakarta.mail.AuthenticationFailedException("bad app password"));
        var sync = new MailSyncService(mail, ingest, true, Duration.ofHours(1));
        assertThatThrownBy(() -> sync.pull(LocalDate.now())).hasMessageContaining("bad app password");
        assertThat(sync.status().lastOk()).isFalse();
        assertThat(sync.status().lastMessage()).isEqualTo("bad app password");
    }
}
