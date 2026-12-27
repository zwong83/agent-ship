package agentship.platform.catalog.domain.model;

import java.util.UUID;

public record CheckRoutesRecord(UUID passNodeId, UUID repairNodeId, int automaticRepairLimit) {}
