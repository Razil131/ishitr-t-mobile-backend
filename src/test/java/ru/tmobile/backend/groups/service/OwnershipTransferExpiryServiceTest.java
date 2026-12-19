package ru.tmobile.backend.groups.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity.TransferStatus;
import ru.tmobile.backend.groups.repository.OwnershipTransferRepository;
import ru.tmobile.backend.notifications.service.DomainNotificationService;

@ExtendWith(MockitoExtension.class)
class OwnershipTransferExpiryServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");
    private static final Instant NOW_INSTANT = Instant.parse("2026-02-10T17:30:00Z");
    private static final OffsetDateTime NOW = NOW_INSTANT.atZone(ZONE).toOffsetDateTime();

    @Mock OwnershipTransferRepository transferRepository;
    @Mock VirtualClockService virtualClock;
    @Mock DomainNotificationService notificationService;

    OwnershipTransferExpiryService service;

    @BeforeEach
    void setUp() {
        service = new OwnershipTransferExpiryService(
                transferRepository, virtualClock, notificationService);
        when(virtualClock.getZone()).thenReturn(ZONE);
        when(virtualClock.instant()).thenReturn(NOW_INSTANT);
    }

    @Test
    void expiresDuePendingTransferAndNotifiesInitiator() {
        OwnershipTransferEntity transfer = new OwnershipTransferEntity();
        transfer.setId(3L);
        transfer.setGroupId(10L);
        transfer.setFromUserId(1L);
        transfer.setToUserId(2L);
        transfer.setStatus(TransferStatus.PENDING);
        transfer.setCreatedAt(NOW.minusHours(25));
        transfer.setExpiresAt(NOW.minusHours(1));
        when(transferRepository.findByStatusAndExpiresAtBefore(TransferStatus.PENDING, NOW))
                .thenReturn(List.of(transfer));

        service.expirePendingTransfers();

        assertEquals(TransferStatus.EXPIRED, transfer.getStatus());
        assertNotNull(transfer.getRespondedAt());
        verify(transferRepository).save(transfer);
        verify(notificationService).notifyTransferExpired(transfer, NOW);
    }
}
