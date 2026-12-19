package ru.tmobile.backend.notifications.push;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Instant;
import java.util.Date;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;

@ExtendWith(MockitoExtension.class)
class GoogleCredentialsAccessTokenProviderTest {

    @Mock GoogleCredentials credentials;

    @Test
    void cachesValidGoogleAccessToken() throws IOException {
        AccessToken token = new AccessToken("first-token", Date.from(Instant.now().plusSeconds(3600)));
        when(credentials.getAccessToken()).thenReturn(token);
        GoogleCredentialsAccessTokenProvider provider = new GoogleCredentialsAccessTokenProvider(credentials);

        assertEquals("first-token", provider.getAccessToken());
        assertEquals("first-token", provider.getAccessToken());

        verify(credentials, times(1)).refresh();
        verify(credentials, times(1)).getAccessToken();
    }

    @Test
    void refreshesExpiredGoogleAccessToken() throws IOException {
        AccessToken expired = new AccessToken("expired", Date.from(Instant.now().minusSeconds(60)));
        AccessToken fresh = new AccessToken("fresh", Date.from(Instant.now().plusSeconds(3600)));
        when(credentials.getAccessToken()).thenReturn(fresh);
        GoogleCredentialsAccessTokenProvider provider = new GoogleCredentialsAccessTokenProvider(credentials);
        ReflectionTestUtils.setField(provider, "cachedToken", expired);

        assertEquals("fresh", provider.getAccessToken());

        verify(credentials, times(1)).refresh();
    }

    @Test
    void wrapsGoogleRefreshFailure() throws IOException {
        org.mockito.Mockito.doThrow(new IOException("token endpoint unavailable"))
                .when(credentials).refresh();
        GoogleCredentialsAccessTokenProvider provider = new GoogleCredentialsAccessTokenProvider(credentials);

        assertThrows(PushDeliveryException.class, provider::getAccessToken);
    }
}
