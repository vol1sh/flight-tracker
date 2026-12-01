package com.tracker.flight.service;

import com.tracker.flight.dto.CreateEmailSubscriptionRequest;
import com.tracker.flight.entity.EmailNotification;
import com.tracker.flight.entity.EmailSubscription;
import com.tracker.flight.entity.Flight;
import com.tracker.flight.repository.EmailNotificationRepository;
import com.tracker.flight.repository.EmailSubscriptionRepository;
import com.tracker.flight.repository.FlightRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailSubscriptionServiceTest {
    private final FlightRepository flights = mock(FlightRepository.class);
    private final EmailSubscriptionRepository subscriptions = mock(EmailSubscriptionRepository.class);
    private final EmailNotificationRepository notifications = mock(EmailNotificationRepository.class);
    private final EmailSubscriptionService service = new EmailSubscriptionService(flights, subscriptions, notifications);
    private final LocalDate date = LocalDate.now(ZoneOffset.UTC).plusDays(1);
    private CreateEmailSubscriptionRequest request(LocalDate date) {
        return new CreateEmailSubscriptionRequest("su-100", date, " TEST@EXAMPLE.COM ");
    }
    private void flightWithStatus(String status) {
        var flight = Flight.builder().flightIata("SU100").flightDate(date).status(status).build();
        when(flights.findForUpdate("SU100", date)).thenReturn(Optional.of(flight));
    }

    @Test void pastAndTooFarDatesAreRejectedBeforeDatabaseAccess() {
        assertThatThrownBy(() -> service.create(request(LocalDate.now(ZoneOffset.UTC).minusDays(1))))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.create(request(LocalDate.now(ZoneOffset.UTC).plusDays(366))))
                .isInstanceOf(RuntimeException.class);
        verifyNoInteractions(flights, subscriptions, notifications);
    }

    @Test void completedFlightCannotBeSubscribedTo() {
        flightWithStatus("LANDED");
        assertThatThrownBy(() -> service.create(request(date))).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(subscriptions, notifications);
    }

    @Test void newSubscriptionIsNormalizedAndConfirmationIsEnqueued() {
        flightWithStatus("SCHEDULED");
        when(subscriptions.findByFlightIataAndFlightDateAndEmailIgnoreCaseAndStatusNot(
                "SU100", date, "test@example.com", "UNSUBSCRIBED")).thenReturn(Optional.empty());
        when(notifications.countRecentConfirmations(eq("test@example.com"), any())).thenReturn(0L);
        var response = service.create(request(date));
        assertThat(response.status()).isEqualTo("PENDING");
        ArgumentCaptor<EmailSubscription> subscription = ArgumentCaptor.forClass(EmailSubscription.class);
        verify(subscriptions).save(subscription.capture());
        assertThat(subscription.getValue().getFlightIata()).isEqualTo("SU100");
        assertThat(subscription.getValue().getEmail()).isEqualTo("test@example.com");
        assertThat(subscription.getValue().getStatus()).isEqualTo("PENDING");
        ArgumentCaptor<EmailNotification> mail = ArgumentCaptor.forClass(EmailNotification.class);
        verify(notifications).save(mail.capture());
        assertThat(mail.getValue().getEventType()).isEqualTo("CONFIRMATION");
        assertThat(mail.getValue().getSubscription()).isSameAs(subscription.getValue());
    }

    @Test void activeSubscriptionNeverCreatesSecondConfirmation() {
        flightWithStatus("SCHEDULED");
        var current = new EmailSubscription();
        current.setStatus("ACTIVE");
        when(subscriptions.findByFlightIataAndFlightDateAndEmailIgnoreCaseAndStatusNot(
                "SU100", date, "test@example.com", "UNSUBSCRIBED")).thenReturn(Optional.of(current));
        var response = service.create(request(date));
        assertThat(response.status()).isEqualTo("PENDING"); // intentionally generic to prevent enumeration
        verify(subscriptions, never()).save(any());
        verify(notifications, never()).save(any());
    }


    @Test void confirmationTokenActivatesPendingSubscriptionOnce() {
        String token = SubscriptionTokens.create();
        var current = new EmailSubscription();
        current.setStatus("PENDING");
        current.setTokenExpiresAt(java.time.Instant.now().plusSeconds(3600));
        current.setConfirmationTokenHash(SubscriptionTokens.hash(token));
        when(subscriptions.findByConfirmationHashForUpdate(SubscriptionTokens.hash(token)))
                .thenReturn(Optional.of(current));
        var result = service.confirm(token);
        assertThat(result.status()).isEqualTo("ACTIVE");
        assertThat(current.getConfirmedAt()).isNotNull();
        assertThat(current.getConfirmationTokenHash()).isNull();
        assertThatThrownBy(() -> service.confirm("invalid-token"))
                .isInstanceOf(RuntimeException.class);
    }

    @Test void expiredConfirmationTokenIsRejected() {
        String token = SubscriptionTokens.create();
        var current = new EmailSubscription();
        current.setStatus("PENDING");
        current.setTokenExpiresAt(java.time.Instant.now().minusSeconds(5));
        when(subscriptions.findByConfirmationHashForUpdate(SubscriptionTokens.hash(token)))
                .thenReturn(Optional.of(current));
        assertThatThrownBy(() -> service.confirm(token)).isInstanceOf(RuntimeException.class);
        assertThat(current.getStatus()).isEqualTo("PENDING");
    }

    @Test void unsubscribeCancelsPendingMessages() {
        String token = SubscriptionTokens.create();
        var current = new EmailSubscription();
        java.util.UUID id = java.util.UUID.randomUUID();
        current.setId(id);
        current.setStatus("ACTIVE");
        when(subscriptions.findByUnsubscribeHashForUpdate(SubscriptionTokens.hash(token)))
                .thenReturn(Optional.of(current));
        var result = service.unsubscribe(token);
        assertThat(result.status()).isEqualTo("UNSUBSCRIBED");
        assertThat(current.getStatus()).isEqualTo("UNSUBSCRIBED");
        verify(notifications).cancelPending(id);
    }

    @Test void excessiveConfirmationRequestsCreateNoExtraMail() {
        flightWithStatus("SCHEDULED");
        when(subscriptions.findByFlightIataAndFlightDateAndEmailIgnoreCaseAndStatusNot(
                "SU100", date, "test@example.com", "UNSUBSCRIBED"))
                .thenReturn(Optional.empty());
        when(notifications.countRecentConfirmations(eq("test@example.com"), any())).thenReturn(5L);
        service.create(request(date));
        verify(subscriptions, never()).save(any());
        verify(notifications, never()).save(any());
    }
}
