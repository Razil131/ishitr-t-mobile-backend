package ru.tmobile.backend.notifications.push;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import ru.tmobile.backend.notifications.dto.PushNotification;

class FcmPushNotificationSenderTest {

    private MockRestServiceServer server;
    private FcmPushNotificationSender sender;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        sender = new FcmPushNotificationSender(builder, () -> "test-access-token", "demo-project", "user-");
    }

    @Test
    void sendsHttpV1MessageToUserTopic() {
        server.expect(once(), requestTo("https://fcm.googleapis.com/v1/projects/demo-project/messages:send"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-access-token"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message.topic").value("user-42"))
                .andExpect(jsonPath("$.message.notification.title").value("Заголовок"))
                .andExpect(jsonPath("$.message.notification.body").value("Текст уведомления"))
                .andExpect(jsonPath("$.message.data.notification_type").value("ANOMALY"))
                .andExpect(jsonPath("$.message.data.subject_user_id").value("1"))
                .andExpect(jsonPath("$.message.data.recipient_user_id").value("42"))
                .andExpect(jsonPath("$.message.android.priority").value("HIGH"))
                .andRespond(withSuccess(
                        "{\"name\":\"projects/demo-project/messages/1\"}",
                        MediaType.APPLICATION_JSON));

        sender.send(new PushNotification(
                42L,
                "Заголовок",
                "Текст уведомления",
                Map.of("notification_type", "ANOMALY", "subject_user_id", "1")));

        server.verify();
    }

    @Test
    void wrapsFcmFailureIntoPushDeliveryException() {
        server.expect(once(), requestTo("https://fcm.googleapis.com/v1/projects/demo-project/messages:send"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(PushDeliveryException.class, () -> sender.send(new PushNotification(
                42L,
                "Заголовок",
                "Текст уведомления",
                Map.of())));

        server.verify();
    }
}
