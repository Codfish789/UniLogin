package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;

import java.util.UUID;

/** Dispatched after a connection first becomes AUTHENTICATED (transaction committed). */
public final class UniLoginAuthSuccessEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthSource authSource;
    private final AuthMethod authMethod;

    public UniLoginAuthSuccessEvent(long timestamp, UUID playerId, String username, AuthSource authSource,
                                    AuthMethod authMethod) {
        super(timestamp);
        this.playerId = playerId;
        this.username = username;
        this.authSource = authSource;
        this.authMethod = authMethod;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public String getUsername() {
        return username;
    }

    public AuthSource getAuthSource() {
        return authSource;
    }

    public AuthMethod getAuthMethod() {
        return authMethod;
    }
}
