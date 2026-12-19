package ru.tmobile.backend.notifications.push;

import java.io.IOException;
import java.time.Instant;
import java.util.Date;

import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;

public final class GoogleCredentialsAccessTokenProvider implements FcmAccessTokenProvider {

    private static final long EXPIRY_MARGIN_SECONDS = 60;

    private final GoogleCredentials credentials;
    private volatile AccessToken cachedToken;

    public GoogleCredentialsAccessTokenProvider(GoogleCredentials credentials) {
        this.credentials = credentials;
    }

    @Override
    public String getAccessToken() {
        AccessToken token = cachedToken;
        if (!isUsable(token)) {
            synchronized (this) {
                token = cachedToken;
                if (!isUsable(token)) {
                    token = refresh();
                    cachedToken = token;
                }
            }
        }
        return token.getTokenValue();
    }

    private boolean isUsable(AccessToken token) {
        if (token == null || token.getTokenValue() == null) {
            return false;
        }
        Date expiration = token.getExpirationTime();
        return expiration != null
                && expiration.toInstant().isAfter(Instant.now().plusSeconds(EXPIRY_MARGIN_SECONDS));
    }

    private AccessToken refresh() {
        try {
            credentials.refresh();
            AccessToken token = credentials.getAccessToken();
            if (token == null || token.getTokenValue() == null) {
                throw new PushDeliveryException("Google credentials did not return an access token");
            }
            return token;
        } catch (IOException e) {
            throw new PushDeliveryException("Failed to obtain Google access token", e);
        }
    }
}
