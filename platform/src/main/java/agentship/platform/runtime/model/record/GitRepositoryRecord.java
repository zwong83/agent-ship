package agentship.platform.runtime.model.record;

import java.util.UUID;

public record GitRepositoryRecord(UUID id, String name, String provider, String providerId) {}
