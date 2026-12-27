package agentship.platform.catalog.model.record;

import java.util.UUID;

public record ConfigHeaderRecord(UUID id, UUID owner, long version) {}
