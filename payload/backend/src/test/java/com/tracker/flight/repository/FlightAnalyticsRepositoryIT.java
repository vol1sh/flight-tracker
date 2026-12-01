package com.tracker.flight.repository;

import com.tracker.flight.AbstractIntegrationTest;
import com.tracker.flight.entity.Flight;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import java.time.Instant;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class FlightAnalyticsRepositoryIT extends AbstractIntegrationTest {
    @Autowired FlightRepository repository;

    @Test void aggregatesRealPostgresRowsNotMockedRepository() {
        var first = LocalDate.of(2026, 9, 1);
        for (int i = 0; i < 10; i++) {
            boolean cancelled = i >= 8;
            Flight f = Flight.builder()
                    .flightIata("QA900").flightDate(first.plusDays(i))
                    .departureIata("SVO").arrivalIata("LED")
                    .scheduledDepartureTime(Instant.parse("2026-09-01T10:00:00Z").plusSeconds(86400L*i))
                    .scheduledArrivalTime(Instant.parse("2026-09-01T12:00:00Z").plusSeconds(86400L*i))
                    .status(cancelled ? "CANCELLED" : "LANDED")
                    .arrivalDelayMinutes(cancelled ? null : i*5)
                    .lastSyncedAt(Instant.parse("2026-09-01T14:00:00Z").plusSeconds(86400L*i))
                    .build();
            repository.save(f);
        }
        repository.flush();
        var summary = repository.getAnalyticsByFlightIata("QA900", first, first.plusDays(9));
        assertThat(summary.getSampleSize()).isEqualTo(10L);
        assertThat(summary.getLandedCount()).isEqualTo(8L);
        assertThat(summary.getCancelledCount()).isEqualTo(2L);
        assertThat(summary.getKnownArrivalDelayCount()).isEqualTo(8L);
        assertThat(summary.getAverageDelayMinutes()).isCloseTo(17.5, org.assertj.core.data.Offset.offset(0.001));
        assertThat(summary.getOnTimeRate()).isCloseTo(0.125, org.assertj.core.data.Offset.offset(0.001));
        assertThat(summary.getCancellationRate()).isCloseTo(0.2, org.assertj.core.data.Offset.offset(0.001));
        var route = repository.getAnalyticsByRoute("SVO", "LED", first, first.plusDays(9));
        assertThat(route.getSampleSize()).isEqualTo(10L);
    }
}
