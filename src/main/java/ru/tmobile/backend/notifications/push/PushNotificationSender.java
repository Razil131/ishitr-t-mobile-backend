package ru.tmobile.backend.notifications.push;

import ru.tmobile.backend.notifications.dto.PushNotification;

public interface PushNotificationSender {

    void send(PushNotification notification);
}
