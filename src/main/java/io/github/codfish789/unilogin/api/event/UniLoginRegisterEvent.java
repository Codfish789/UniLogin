package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.RegistrationTrigger;

import java.util.UUID;

/** Dispatched after a new account row has been created and committed. */
public final class UniLoginRegisterEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthSource authSource;
    private final RegistrationTrigger trigger;

    public UniLoginRegisterEvent(long timestamp, UUID playerId, String username, AuthSource authSource,
                                 RegistrationTrigger trigger) {
        super(timestamp);
        this.playerId = playerId;
        this.username = username;
        this.authSource = authSource;
        this.trigger = trigger;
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

    public RegistrationTrigger getTrigger() {
        return trigger;
    }
}
