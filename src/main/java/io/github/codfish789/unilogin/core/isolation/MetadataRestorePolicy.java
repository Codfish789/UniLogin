package io.github.codfish789.unilogin.core.isolation;

import java.util.List;
import java.util.Set;

/**
 * task-212 (same source as 1.21.1-Forge task-205 / legacy-client task-200 P1): locked-metadata
 * restore policy for the older Forge branches.
 *
 * <p><b>Root cause:</b> the locked-info filter buffered team/objective/bossbar packets into the
 * replay queue while the client was locked. On auth the queue was replayed (team create, objective
 * ADD, bossbar add) and then {@code resyncMetadataAfterAuth()} sent the same creates again: the
 * vanilla client's second team create logs "Requested creation of existing team" and the second
 * objective ADD throws "An objective with the name ... already exists!" -> Network Protocol Error.
 * A client may also already hold metadata objects from earlier packets at join time.</p>
 *
 * <p><b>Rule:</b> metadata packets are never buffered for replay; the auth resync is the single
 * source of truth and always clears/removes the client-side model ({@link #requiresClearBeforeRestore()})
 * before sending the current state. Non-metadata locked-info packets (player info, chat, tab
 * header, ...) keep their existing bounded capture/replay behaviour.</p>
 */
public final class MetadataRestorePolicy {
    private MetadataRestorePolicy() {
    }

    private static final Set<String> METADATA_CLASSES = Set.of(
            "ClientboundBossEventPacket",
            "ClientboundSetDisplayObjectivePacket",
            "ClientboundSetObjectivePacket",
            "ClientboundSetScorePacket",
            "ClientboundResetScorePacket",
            "ClientboundSetPlayerTeamPacket");

    /** True for packets that populate the team/scoreboard/display/bossbar client model. */
    public static boolean isLockedMetadataPacket(String packetClassSimpleName) {
        return packetClassSimpleName != null && METADATA_CLASSES.contains(packetClassSimpleName);
    }

    /**
     * True when a locked-info packet that was dropped may be put in the bounded replay queue.
     * Metadata is excluded: it is rebuilt from current server state by the auth resync exactly once.
     */
    public static boolean shouldBufferForReplay(String packetClassSimpleName) {
        return !isLockedMetadataPacket(packetClassSimpleName);
    }

    /** Restore must remove any already-present client-side team/objective/display/bossbar objects. */
    public static boolean requiresClearBeforeRestore() {
        return true;
    }

    /** Ordered restore plan: clear existing client model, then send the current server state. */
    public static List<String> restoreSteps() {
        return List.of("CLEAR_EXISTING", "SEND_CURRENT_STATE");
    }
}
