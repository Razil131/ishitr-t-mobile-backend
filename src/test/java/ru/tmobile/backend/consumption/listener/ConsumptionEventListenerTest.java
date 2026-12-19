package ru.tmobile.backend.consumption.listener;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.OffsetDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.consumption.dto.ConsumptionEventDto;
import ru.tmobile.backend.consumption.service.ConsumptionEventService;

@ExtendWith(MockitoExtension.class)
class ConsumptionEventListenerTest {
    private static final String E1 = "11111111-1111-1111-1111-111111111111";
    private static final String E2 = "22222222-2222-2222-2222-222222222222";
    private static final String E3 = "33333333-3333-3333-3333-333333333333";

    @Mock ConsumptionEventService service;
    ConsumptionEventListener listener;

    @BeforeEach void up() { listener = new ConsumptionEventListener(service); }

    @Test void skipsNullEvent() {
        assertDoesNotThrow(() -> listener.listenConsumptionEvents(null));
        verify(service, never()).saveConsumptionEvent(any(), any(), any(), any(), any(), any());
    }

    @Test void skipsEventWithMissingRequiredFields() {
        ConsumptionEventDto dto = new ConsumptionEventDto(null, 1L, "TRAFFIC", 10.0, "2026-01-01T00:00:00Z", null);
        listener.listenConsumptionEvents(dto);
        verify(service, never()).saveConsumptionEvent(any(), any(), any(), any(), any(), any());
    }

    @Test void skipsEventWithNullAmount() {
        ConsumptionEventDto dto = new ConsumptionEventDto(E1, 1L, "TRAFFIC", null, "2026-01-01T00:00:00Z", 5L);
        listener.listenConsumptionEvents(dto);
        verify(service, never()).saveConsumptionEvent(any(), any(), any(), any(), any(), any());
    }

    @Test void skipsEventWithZeroAmount() {
        ConsumptionEventDto dto = new ConsumptionEventDto(E1, 1L, "TRAFFIC", 0.0, "2026-01-01T00:00:00Z", 5L);
        listener.listenConsumptionEvents(dto);
        verify(service, never()).saveConsumptionEvent(any(), any(), any(), any(), any(), any());
    }

    @Test void skipsEventWithNegativeAmount() {
        ConsumptionEventDto dto = new ConsumptionEventDto(E1, 1L, "TRAFFIC", -5.0, "2026-01-01T00:00:00Z", 5L);
        listener.listenConsumptionEvents(dto);
        verify(service, never()).saveConsumptionEvent(any(), any(), any(), any(), any(), any());
    }

    @Test void skipsEventWithNonFiniteAmount() {
        ConsumptionEventDto nan = new ConsumptionEventDto(E1, 1L, "TRAFFIC", Double.NaN, "2026-01-01T00:00:00Z", 5L);
        ConsumptionEventDto positiveInfinity =
            new ConsumptionEventDto(E1, 1L, "TRAFFIC", Double.POSITIVE_INFINITY, "2026-01-01T00:00:00Z", 5L);

        listener.listenConsumptionEvents(nan);
        listener.listenConsumptionEvents(positiveInfinity);

        verify(service, never()).saveConsumptionEvent(any(), any(), any(), any(), any(), any());
    }

    @Test void skipsEventWithMalformedEventId() {
        ConsumptionEventDto dto = new ConsumptionEventDto("not-a-uuid", 1L, "TRAFFIC", 10.0, "2026-01-01T00:00:00Z", 5L);
        listener.listenConsumptionEvents(dto);
        verify(service, never()).saveConsumptionEvent(any(), any(), any(), any(), any(), any());
    }

    @Test void skipsEventWithInvalidResourceType() {
        ConsumptionEventDto dto = new ConsumptionEventDto(E1, 1L, "SMS", 10.0, "2026-01-01T00:00:00Z", 5L);
        listener.listenConsumptionEvents(dto);
        verify(service, never()).saveConsumptionEvent(any(), any(), any(), any(), any(), any());
    }

    @Test void forwardsValidTrafficEventToService() {
        String ts = "2026-01-15T12:00:00Z";
        ConsumptionEventDto dto = new ConsumptionEventDto(E1, 1L, "TRAFFIC", 25.5, ts, 7L);
        listener.listenConsumptionEvents(dto);
        verify(service).saveConsumptionEvent(eq(E1), eq(1L), eq("TRAFFIC"), eq(25.5),
            eq(OffsetDateTime.parse(ts)), eq(7L));
    }

    @Test void forwardsValidMinutesEventToService() {
        String ts = "2026-01-15T12:00:00Z";
        ConsumptionEventDto dto = new ConsumptionEventDto(E1, 1L, "MINUTES", 3.0, ts, null);
        listener.listenConsumptionEvents(dto);
        verify(service).saveConsumptionEvent(eq(E1), eq(1L), eq("MINUTES"), eq(3.0),
            eq(OffsetDateTime.parse(ts)), isNull());
    }

    @Test void skipsEventWithMalformedTimestamp() {
        ConsumptionEventDto dto = new ConsumptionEventDto(E3, 1L, "TRAFFIC", 1.0, "not-a-date", 5L);
        assertDoesNotThrow(() -> listener.listenConsumptionEvents(dto));
        verify(service, never()).saveConsumptionEvent(any(), any(), any(), any(), any(), any());
    }

    @Test void propagatesUnexpectedExceptionFromService() {
        ConsumptionEventDto dto = new ConsumptionEventDto(E2, 2L, "MINUTES", 3.0, "2026-01-15T12:00:00Z", 8L);
        RuntimeException ex = new RuntimeException("db down");
        doThrow(ex).when(service).saveConsumptionEvent(any(), any(), any(), any(), any(), any());
        RuntimeException thrown = assertThrows(RuntimeException.class, () -> listener.listenConsumptionEvents(dto));
        assertSame(ex, thrown);
    }
}
