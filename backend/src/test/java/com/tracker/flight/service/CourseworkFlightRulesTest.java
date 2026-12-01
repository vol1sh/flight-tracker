package com.tracker.flight.service;

import com.tracker.flight.entity.Flight;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class CourseworkFlightRulesTest {
    @ParameterizedTest
    @ValueSource(strings = {"SU100", "su-100", "  Su100  "})
    void equivalentFlightNumbersShareIdentity(String input) {
        assertEquals("SU100", FlightFilters.flightNumber(input));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"SU", "SU12345", "SU 100", "../SU100", "INVALID"})
    void malformedFlightNumberRejected(String input) {
        var error = assertThrows(ResponseStatusException.class, () -> FlightFilters.flightNumber(input));
        assertEquals(400, error.getStatusCode().value());
    }

    @Test
    void analyticsPeriodHasInclusive366DayLimit() {
        LocalDate start = LocalDate.of(2024, 1, 1);
        assertDoesNotThrow(() -> FlightFilters.period(start, start.plusDays(365)));
        assertThrows(ResponseStatusException.class, () -> FlightFilters.period(start, start.plusDays(366)));
        assertThrows(ResponseStatusException.class, () -> FlightFilters.period(start, start.minusDays(1)));
        assertThrows(ResponseStatusException.class, () -> FlightFilters.period(null, start));
    }

    @Test
    void airportCodeNormalizedAndValidated() {
        assertEquals("SVO", FlightFilters.airport(" svo "));
        assertThrows(ResponseStatusException.class, () -> FlightFilters.airport("SVO1"));
        assertThrows(ResponseStatusException.class, () -> FlightFilters.airport(null));
    }

    @Test
    void identicalObservationDoesNotCreateDuplicateHistory() {
        Flight f = Flight.builder().status("SCHEDULED").delayMinutes(0).build();
        var snapshot = FlightChangeDetector.capture(f);
        f.setLastSyncedAt(Instant.now());
        assertTrue(FlightChangeDetector.detect(snapshot, f).isEmpty());
    }

    @Test
    void delayChangeWithoutStatusChangeCreatesHistory() {
        Flight f = Flight.builder().status("DELAYED").delayMinutes(10).build();
        var snapshot = FlightChangeDetector.capture(f);
        f.setDelayMinutes(35);
        var entry = FlightChangeDetector.detect(snapshot, f).orElseThrow();
        assertEquals("DELAYED", entry.getPreviousStatus());
        assertEquals("DELAYED", entry.getNewStatus());
        assertEquals(35, entry.getDelayMinutes());
    }

    @Test
    void arrivalForecastChangeIsAnEventEvenWithoutDelayChange() {
        Flight f = Flight.builder().status("ACTIVE").delayMinutes(0).build();
        var snapshot = FlightChangeDetector.capture(f);
        Instant forecast = Instant.parse("2026-10-25T12:15:00Z");
        f.setEstimatedArrival(forecast);
        assertEquals(forecast, FlightChangeDetector.detect(snapshot, f).orElseThrow().getEstimatedArrival());
    }

    @Test
    void firstObservationHasNoPreviousStatus() {
        Flight f = Flight.builder().status("SCHEDULED").delayMinutes(0).build();
        var entry = FlightChangeDetector.initialState(f);
        assertNull(entry.getPreviousStatus());
        assertEquals("SCHEDULED", entry.getNewStatus());
    }
}
