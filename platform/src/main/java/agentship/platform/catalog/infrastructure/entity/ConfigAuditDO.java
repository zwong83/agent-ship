package agentship.platform.catalog.infrastructure.entity;

import java.util.UUID;

public record ConfigAuditDO(UUID id, String request, UUID actor, String kind, UUID object, String action) {}
