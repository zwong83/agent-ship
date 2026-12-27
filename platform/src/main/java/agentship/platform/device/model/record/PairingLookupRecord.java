package agentship.platform.device.model.record;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

public record PairingLookupRecord(UUID id, UUID accountId, UUID sessionId, String pairedOrigin, Instant expiresAt,
        Timestamp consumedAt) {}
