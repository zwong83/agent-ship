package agentship.platform.device.application.command;

import java.sql.Timestamp;
import java.util.UUID;

public record IssueChallengeCommand(UUID id, UUID actor, UUID session, byte[] nonce, String origin,
        Timestamp expires) {}
