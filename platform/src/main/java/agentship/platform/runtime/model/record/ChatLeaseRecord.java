package agentship.platform.runtime.model.record;

import java.time.Instant;

public record ChatLeaseRecord(long epoch, Instant heartbeatDue) {}
