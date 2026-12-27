package agentship.platform.runtime.model.record;

import java.sql.Timestamp;
import java.util.UUID;

public record OperatorActionRecord(UUID attemptId, String action, Timestamp operatedAt, String displayName) {}
