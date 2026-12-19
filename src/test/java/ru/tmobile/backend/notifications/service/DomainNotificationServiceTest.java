package ru.tmobile.backend.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationType;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class DomainNotificationServiceTest {

    private static final OffsetDateTime NOW =
            OffsetDateTime.of(2026, 2, 10, 17, 30, 0, 0, ZoneOffset.UTC);

    @Mock NotificationDispatchService dispatchService;
    @Mock UserRepository userRepository;

    DomainNotificationService service;

    @BeforeEach
    void setUp() {
        service = new DomainNotificationService(dispatchService, userRepository);
    }

    @Test
    void limitExceededNotifiesParticipantWithLimitAndUsage() {
        service.notifyLimitExceeded(10L, 5L, ResourceType.TRAFFIC, 60.0, 50.0, NOW);

        Enqueued message = captureOne();
        assertEquals(NotificationType.LIMIT_EXCEEDED, message.type());
        assertEquals(5L, message.recipient());
        assertEquals(10L, message.groupId());
        assertEquals("Доступ ограничен", message.title());
        assertTrue(message.body().contains("50.00 ГБ"));
        assertTrue(message.body().contains("60.00 ГБ"));
        assertEquals("TRAFFIC", message.data().get("resource_type"));
        assertEquals("60.0", message.data().get("used_value"));
        assertEquals("50.0", message.data().get("limit_value"));
        assertTrue(message.deduplicationKey().startsWith("LIMIT_EXCEEDED:10:5:TRAFFIC:"));
    }

    @Test
    void memberLeftNotifiesOwnerWithMemberName() {
        when(userRepository.findById(5L)).thenReturn(Optional.of(user(5L, "Анна")));

        service.notifyMemberLeft(10L, 1L, 5L, NOW);

        Enqueued message = captureOne();
        assertEquals(NotificationType.MEMBER_LEFT, message.type());
        assertEquals(1L, message.recipient());
        assertEquals("Участник покинул группу", message.title());
        assertTrue(message.body().contains("Анна"));
        assertEquals("5", message.data().get("subject_user_id"));
    }

    @Test
    void memberExcludedNotifiesBothOwnerAndExcludedParticipant() {
        when(userRepository.findById(5L)).thenReturn(Optional.of(user(5L, "Анна")));

        service.notifyMemberExcluded(10L, 1L, 5L, NOW);

        List<Enqueued> messages = captureMany(2);
        assertEquals(List.of(1L, 5L), messages.stream().map(Enqueued::recipient).toList());
        assertTrue(messages.stream().allMatch(message ->
                message.type() == NotificationType.MEMBER_EXCLUDED));
        assertTrue(messages.get(1).body().contains("исключил вас"));
        assertEquals("5", messages.get(1).data().get("subject_user_id"));
    }

    @Test
    void transferRequestedGoesToTargetWithActionsAndExpiration() {
        OwnershipTransferEntity transfer = transfer();

        service.notifyTransferRequested(transfer, NOW);

        Enqueued message = captureOne();
        assertEquals(NotificationType.OWNERSHIP_TRANSFER_REQUESTED, message.type());
        assertEquals(2L, message.recipient());
        assertEquals("ACCEPT,DECLINE", message.data().get("actions"));
        assertEquals(transfer.getExpiresAt().toString(), message.data().get("expires_at"));
        assertEquals("3", message.data().get("transfer_id"));
    }

    @Test
    void transferAcceptedNotifiesBothFormerAndNewOwner() {
        service.notifyTransferAccepted(transfer(), NOW);

        List<Enqueued> messages = captureMany(2);
        assertEquals(List.of(1L, 2L), messages.stream().map(Enqueued::recipient).toList());
        assertTrue(messages.stream().allMatch(message ->
                message.type() == NotificationType.OWNERSHIP_TRANSFER_ACCEPTED));
        assertEquals("1", messages.get(1).data().get("previous_owner_id"));
        assertEquals("2", messages.get(1).data().get("new_owner_id"));
    }

    @Test
    void transferOutcomesGoToDocumentedRecipients() {
        OwnershipTransferEntity transfer = transfer();

        service.notifyTransferDeclined(transfer, NOW);
        service.notifyTransferCancelled(transfer, NOW);
        service.notifyTransferExpired(transfer, NOW);
        service.notifyTransferFailed(transfer, "MEMBER_LEFT", NOW);

        List<Enqueued> messages = captureMany(4);
        assertEquals(List.of(1L, 2L, 1L, 1L), messages.stream().map(Enqueued::recipient).toList());
        assertEquals(List.of(
                NotificationType.OWNERSHIP_TRANSFER_DECLINED,
                NotificationType.OWNERSHIP_TRANSFER_CANCELLED,
                NotificationType.OWNERSHIP_TRANSFER_EXPIRED,
                NotificationType.OWNERSHIP_TRANSFER_FAILED),
                messages.stream().map(Enqueued::type).toList());
        assertTrue(messages.get(2).body().contains("истекло"));
        assertTrue(messages.get(3).body().contains("покинул группу"));
        assertEquals("MEMBER_LEFT", messages.get(3).data().get("reason"));
        assertEquals("3", messages.get(0).data().get("transfer_id"));
    }

    @Test
    void groupDisbandedNotifiesEveryFormerParticipant() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user(1L, "Иван")));

        service.notifyGroupDisbanded(10L, 1L, List.of(1L, 5L), NOW);

        List<Enqueued> messages = captureMany(2);
        assertEquals(List.of(1L, 5L), messages.stream().map(Enqueued::recipient).toList());
        assertTrue(messages.stream().allMatch(message ->
                message.type() == NotificationType.GROUP_DISBANDED));
        assertTrue(messages.get(1).body().contains("Иван"));
        assertEquals("2", messages.get(0).data().get("members_count_at_disband"));
    }

    private Enqueued captureOne() {
        return captureMany(1).get(0);
    }

    private List<Enqueued> captureMany(int count) {
        ArgumentCaptor<NotificationType> type = ArgumentCaptor.forClass(NotificationType.class);
        ArgumentCaptor<Long> recipient = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<Long> groupId = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> title = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> data = ArgumentCaptor.forClass(Map.class);
        verify(dispatchService, times(count)).enqueue(
                type.capture(),
                recipient.capture(),
                groupId.capture(),
                key.capture(),
                title.capture(),
                body.capture(),
                data.capture(),
                isNull(),
                isNull(),
                eq(NOW));
        return java.util.stream.IntStream.range(0, count)
                .mapToObj(i -> new Enqueued(
                        type.getAllValues().get(i),
                        recipient.getAllValues().get(i),
                        groupId.getAllValues().get(i),
                        key.getAllValues().get(i),
                        title.getAllValues().get(i),
                        body.getAllValues().get(i),
                        data.getAllValues().get(i)))
                .toList();
    }

    private OwnershipTransferEntity transfer() {
        OwnershipTransferEntity transfer = new OwnershipTransferEntity();
        transfer.setId(3L);
        transfer.setGroupId(10L);
        transfer.setFromUserId(1L);
        transfer.setToUserId(2L);
        transfer.setStatus(OwnershipTransferEntity.TransferStatus.PENDING);
        transfer.setCreatedAt(NOW);
        transfer.setExpiresAt(NOW.plusHours(24));
        return transfer;
    }

    private UserEntity user(long id, String name) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setName(name);
        return user;
    }

    private record Enqueued(
            NotificationType type,
            long recipient,
            Long groupId,
            String deduplicationKey,
            String title,
            String body,
            Map<String, String> data) {}
}
