package agentship.platform.device.model.record;

import java.sql.Timestamp;

public record DeviceProofRecord(String mode, byte[] key, String codex, Timestamp seen) {}
