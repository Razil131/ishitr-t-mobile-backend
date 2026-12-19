package ru.tmobile.backend.notifications.push;

import lombok.extern.slf4j.Slf4j;
import ru.tmobile.backend.notifications.dto.PushNotification;

@Slf4j
public class LoggingPushNotificationSender implements PushNotificationSender {

    @Override
    public void send(PushNotification notification) {
        log.info("Push notification sent via log provider: recipient={}, title=\"{}\", body=\"{}\", data={}",
                notification.recipientUserId(), notification.title(), notification.body(), notification.data());
    }
}
