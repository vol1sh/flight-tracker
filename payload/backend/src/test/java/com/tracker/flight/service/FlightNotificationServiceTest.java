package com.tracker.flight.service;

import com.tracker.flight.entity.EmailNotification;
import com.tracker.flight.entity.EmailSubscription;
import com.tracker.flight.entity.Flight;
import com.tracker.flight.entity.FlightStatusLog;
import com.tracker.flight.repository.EmailNotificationRepository;
import com.tracker.flight.repository.EmailSubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.time.LocalDate;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FlightNotificationServiceTest {
    private final EmailSubscriptionRepository subscriptions = mock(EmailSubscriptionRepository.class);
    private final EmailNotificationRepository notifications = mock(EmailNotificationRepository.class);
    private final FlightNotificationService service = new FlightNotificationService(subscriptions, notifications);
    private final LocalDate date = LocalDate.of(2026, 11, 24);

    private FlightStatusLog changedFlight() {
        var flight = Flight.builder().flightIata("ZZ1002").flightDate(date).status("DELAYED")
                .delayMinutes(30).build();
        return FlightStatusLog.builder().id(123L).flight(flight).previousStatus("SCHEDULED")
                .newStatus("DELAYED").delayMinutes(30).build();
    }

    @Test void noActiveSubscriberMeansNoNotification() {
        when(subscriptions.findByFlightIataAndFlightDateAndStatus("ZZ1002", date, "ACTIVE"))
                .thenReturn(List.of());
        service.enqueue(changedFlight(), new FlightChangeDetector.Snapshot("SCHEDULED", 0, null, null, null));
        verifyNoInteractions(notifications);
    }

    @Test void statusAndDelayChangeAreEnqueuedForActiveSubscriber() {
        var subscriber = new EmailSubscription();
        subscriber.setStatus("ACTIVE");
        when(subscriptions.findByFlightIataAndFlightDateAndStatus("ZZ1002", date, "ACTIVE"))
                .thenReturn(List.of(subscriber));
        service.enqueue(changedFlight(), new FlightChangeDetector.Snapshot("SCHEDULED", 0, null, null, null));
        var cap = ArgumentCaptor.forClass(EmailNotification.class);
        verify(notifications).save(cap.capture());
        assertThat(cap.getValue().getSubscription()).isSameAs(subscriber);
        assertThat(cap.getValue().getEventKey()).isEqualTo("flight:123");
        assertThat(cap.getValue().getEventType()).isEqualTo("FLIGHT_CHANGED");
        assertThat(cap.getValue().getBody()).contains("SCHEDULED", "DELAYED", "30");
    }
}
