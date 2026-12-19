package ru.tmobile.backend.notifications.push;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import ru.tmobile.backend.notifications.dto.PushNotification;

public final class FcmPushNotificationSender implements PushNotificationSender {

    private static final String FCM_BASE_URL = "https://fcm.googleapis.com/v1/projects/";

    private final RestClient restClient;
    private final FcmAccessTokenProvider accessTokenProvider;
    private final String endpoint;
    private final String topicPrefix;

    public FcmPushNotificationSender(
            RestClient.Builder restClientBuilder,
            FcmAccessTokenProvider accessTokenProvider,
            String projectId,
            String topicPrefix) {
        this.restClient = restClientBuilder.build();
        this.accessTokenProvider = accessTokenProvider;
        this.endpoint = FCM_BASE_URL + projectId + "/messages:send";
        this.topicPrefix = topicPrefix;
    }

    @Override
    public void send(PushNotification notification) {
        String accessToken = accessTokenProvider.getAccessToken();

        Map<String, String> data = new LinkedHashMap<>(notification.data());
        data.put("recipient_user_id", Long.toString(notification.recipientUserId()));

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("topic", topicPrefix + notification.recipientUserId());
        message.put("notification", Map.of(
                "title", notification.title(),
                "body", notification.body()));
        message.put("data", data);
        message.put("android", Map.of("priority", "HIGH"));

        try {
            restClient.post()
                    .uri(endpoint)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("message", message))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new PushDeliveryException("FCM rejected the push notification", e);
        }
    }
}
