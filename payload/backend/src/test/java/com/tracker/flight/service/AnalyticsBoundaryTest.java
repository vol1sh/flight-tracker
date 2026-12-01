package com.tracker.flight.service;

import com.tracker.flight.dto.FlightAnalyticsSummaryDto;
import com.tracker.flight.repository.FlightRepository;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AnalyticsBoundaryTest {
    private final FlightRepository repo = mock(FlightRepository.class);
    private final AnalyticsService service = new AnalyticsService(repo);
    private final LocalDate from = LocalDate.of(2026, 10, 1);

    private FlightAnalyticsSummaryDto observation(long completed, long landed, long known) {
        var summary = mock(FlightAnalyticsSummaryDto.class);
        when(summary.getSampleSize()).thenReturn(completed);
        when(summary.getLandedCount()).thenReturn(landed);
        when(summary.getCancelledCount()).thenReturn(completed-landed);
        when(summary.getKnownArrivalDelayCount()).thenReturn(known);
        when(summary.getAverageDelayMinutes()).thenReturn(10.0);
        when(summary.getOnTimeRate()).thenReturn(0.25);
        when(summary.getCancellationRate()).thenReturn(landed==completed ? 0.0 : (double)(completed-landed)/completed);
        when(repo.getAnalyticsByFlightIata(anyString(), any(), any())).thenReturn(summary);
        return summary;
    }

    @Test void nineCompletedFlightsAreInsufficient() {
        observation(9, 9, 9);
        var result = service.getFlightAnalytics("QA100", from, from.plusDays(30));
        assertThat(result.dataSufficient()).isFalse();
        assertThat(result.averageDelayMinutes()).isNull();
        assertThat(result.message()).contains("10");
    }

    @Test void tenWithExactlyEightyPercentCoverageAreEnough() {
        observation(10, 10, 8);
        var result = service.getFlightAnalytics("QA100", from, from.plusDays(30));
        assertThat(result.dataSufficient()).isTrue();
        assertThat(result.averageDelayMinutes()).isEqualTo(10.0);
        assertThat(result.reliabilityScore()).isEqualTo(95.0);
    }

    @Test void insufficientArrivalDelayCoverageMasksMetrics() {
        observation(10, 10, 7);
        var result = service.getFlightAnalytics("QA100", from, from.plusDays(30));
        assertThat(result.dataSufficient()).isFalse();
        assertThat(result.reliabilityScore()).isNull();
    }
}
