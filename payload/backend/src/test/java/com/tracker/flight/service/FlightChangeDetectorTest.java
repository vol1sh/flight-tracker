package com.tracker.flight.service;

import com.tracker.flight.entity.Flight;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.assertThat;

class FlightChangeDetectorTest {
    @Test void unchangedSnapshotDoesNotCreateDuplicateHistory() {
        var flight = Flight.builder().flightIata("SU100").flightDate(LocalDate.of(2026, 10, 20))
                .status("SCHEDULED").delayMinutes(0).build();
        var before = FlightChangeDetector.capture(flight);
        assertThat(FlightChangeDetector.detect(before, flight)).isEmpty();
    }

    @Test void statusChangeProducesCorrectHistoryEntry() {
        var flight = Flight.builder().flightIata("SU100").flightDate(LocalDate.of(2026, 10, 20))
                .status("SCHEDULED").delayMinutes(0).build();
        var before = FlightChangeDetector.capture(flight);
        flight.setStatus("DELAYED");
        flight.setDelayMinutes(25);
        var history = FlightChangeDetector.detect(before, flight);
        assertThat(history).isPresent();
        assertThat(history.get().getPreviousStatus()).isEqualTo("SCHEDULED");
        assertThat(history.get().getNewStatus()).isEqualTo("DELAYED");
        assertThat(history.get().getDelayMinutes()).isEqualTo(25);
    }
}
