package agentship.platform.device.application.command;

import java.sql.Timestamp;
import java.util.UUID;

public record IssuePairingCommand(UUID id, UUID actor, UUID session, byte[] digest, String origin,
        Timestamp expires) {}
