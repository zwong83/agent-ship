package agentship.platform.runtime.model.record;

import java.util.UUID;

public record ChatLeaseKeyRecord(UUID run, UUID actor, UUID session, UUID tab) {}
