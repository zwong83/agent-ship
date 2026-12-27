package agentship.platform.device.model.record;

import java.sql.Timestamp;
import java.util.UUID;

public record DeviceStatusRecord(UUID id, String displayName, String mode, String codexStatus,
        Timestamp lastSeenAt, Boolean online) {}
