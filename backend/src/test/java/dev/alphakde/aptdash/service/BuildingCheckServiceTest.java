package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class BuildingCheckServiceTest {
    private final IngestService ingest = mock(IngestService.class);

    @Test
    void checksEachPendingListingInTheBackground() {
        when(ingest.needingBuildingCheck()).thenReturn(List.of(1L, 2L), List.of());
        when(ingest.checkBuilding(1L)).thenThrow(new IllegalStateException("service unavailable"));
        var checks = new BuildingCheckService(ingest);
        checks.checkSoon();
        verify(ingest, timeout(2000)).checkBuilding(2L); // one failure doesn't stop the rest
    }

    @Test
    void askingWhileRunningGoesRoundOnceMore() throws Exception {
        var inFirstPass = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(ingest.needingBuildingCheck()).thenReturn(List.of(1L), List.of(2L), List.of());
        when(ingest.checkBuilding(1L)).thenAnswer(inv -> {
            inFirstPass.countDown();
            release.await();
            return true;
        });
        var checks = new BuildingCheckService(ingest);
        checks.checkSoon();
        assertThat(inFirstPass.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(checks.running()).isTrue();
        assertThat(checks.remaining()).isEqualTo(1);
        checks.checkSoon(); // a pull finished meanwhile: its new listings must be picked up too
        release.countDown();
        verify(ingest, timeout(2000)).checkBuilding(2L);
    }

    @Test
    void nearbyCrimeIsCheckedFirstInTheSamePass() {
        when(ingest.needingBuildingCheck()).thenReturn(List.of(1L), List.of());
        when(ingest.needingCrimeCheck()).thenReturn(List.of(1L, 3L), List.of());
        var checks = new BuildingCheckService(ingest);
        checks.checkSoon();
        var order = org.mockito.Mockito.inOrder(ingest);
        verify(ingest, timeout(2000)).checkBuilding(1L);
        order.verify(ingest).checkCrime(3L); // crime first: quicker, and building records refresh weekly
        order.verify(ingest).checkBuilding(1L);
    }
}
