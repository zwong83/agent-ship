package agentship.platform.device.model.record;

import java.sql.Timestamp;
import java.time.Instant;

public record DeviceChallengeRecord(byte[] nonce, Instant expires, Timestamp consumed) {}
