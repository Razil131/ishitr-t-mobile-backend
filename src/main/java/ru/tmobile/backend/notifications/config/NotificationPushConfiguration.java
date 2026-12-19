package ru.tmobile.backend.notifications.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import com.google.auth.oauth2.GoogleCredentials;

import ru.tmobile.backend.notifications.push.FcmPushNotificationSender;
import ru.tmobile.backend.notifications.push.GoogleCredentialsAccessTokenProvider;
import ru.tmobile.backend.notifications.push.LoggingPushNotificationSender;
import ru.tmobile.backend.notifications.push.PushNotificationSender;

@Configuration
@EnableScheduling
public class NotificationPushConfiguration {

    private static final String FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging";

    @Bean
    @ConditionalOnProperty(
            prefix = "notifications.push",
            name = "provider",
            havingValue = "log",
            matchIfMissing = true)
    public PushNotificationSender loggingPushNotificationSender() {
        return new LoggingPushNotificationSender();
    }

    @Bean
    @ConditionalOnProperty(prefix = "notifications.push", name = "provider", havingValue = "fcm")
    public PushNotificationSender fcmPushNotificationSender(
            @Value("${notifications.push.fcm.project-id:}") String projectId,
            @Value("${notifications.push.fcm.credentials-location:}") String credentialsLocation,
            @Value("${notifications.push.fcm.topic-prefix:user-}") String topicPrefix) {
        if (projectId.isBlank()) {
            throw new IllegalStateException("notifications.push.fcm.project-id must be configured for FCM");
        }
        if (credentialsLocation.isBlank()) {
            throw new IllegalStateException("notifications.push.fcm.credentials-location must be configured for FCM");
        }
        if (topicPrefix.isBlank()) {
            throw new IllegalStateException("notifications.push.fcm.topic-prefix must not be blank");
        }

        GoogleCredentials credentials = loadCredentials(credentialsLocation);
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(3));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        return new FcmPushNotificationSender(
                RestClient.builder().requestFactory(requestFactory),
                new GoogleCredentialsAccessTokenProvider(credentials),
                projectId.trim(),
                topicPrefix);
    }

    private GoogleCredentials loadCredentials(String location) {
        try (InputStream input = Files.newInputStream(Path.of(location))) {
            return GoogleCredentials.fromStream(input).createScoped(FCM_SCOPE);
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("Failed to load FCM service account credentials", e);
        }
    }
}
