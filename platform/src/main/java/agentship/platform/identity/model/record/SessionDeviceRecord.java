package agentship.platform.identity.model.record;

import java.time.OffsetDateTime;
import java.util.UUID;

public record SessionDeviceRecord(UUID id, String label, OffsetDateTime lastUsed) {}
