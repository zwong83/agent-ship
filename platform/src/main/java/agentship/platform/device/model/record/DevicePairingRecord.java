package agentship.platform.device.model.record;

import agentship.platform.shared.model.record.ActorRecord;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

public record DevicePairingRecord(UUID id, ActorRecord actor, String origin, Instant expires, Timestamp consumed) {}
