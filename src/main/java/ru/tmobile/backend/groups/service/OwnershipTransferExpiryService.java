package ru.tmobile.backend.groups.service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity.TransferStatus;
import ru.tmobile.backend.groups.repository.OwnershipTransferRepository;
import ru.tmobile.backend.notifications.service.DomainNotificationService;

@Service
@RequiredArgsConstructor
public class OwnershipTransferExpiryService {

    private final OwnershipTransferRepository ownershipTransferRepository;
    private final VirtualClockService virtualClock;
    private final DomainNotificationService domainNotificationService;

    @Scheduled(fixedDelayString = "${groups.ownership-transfer-expiry.poll-interval-ms:5000}")
    @Transactional
    public void expirePendingTransfers() {
        ZoneId zone = virtualClock.getZone();
        OffsetDateTime now = virtualClock.instant().atZone(zone).toOffsetDateTime();
        List<OwnershipTransferEntity> expired = ownershipTransferRepository
                .findByStatusAndExpiresAtBefore(TransferStatus.PENDING, now);
        for (OwnershipTransferEntity transfer : expired) {
            transfer.setStatus(TransferStatus.EXPIRED);
            transfer.setRespondedAt(now);
            ownershipTransferRepository.save(transfer);
            domainNotificationService.notifyTransferExpired(transfer, now);
        }
    }
}
