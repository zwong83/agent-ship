package agentship.platform.catalog.domain.model;

import java.util.List;
import java.util.UUID;

public record WorkflowNodeRecord(UUID id, String name, String type, String purpose, boolean collectRequirements,
        List<UUID> dependencies, UUID coordinatorId, List<UUID> agentIds, String agentOrder,
        CheckRoutesRecord checkRoutes, WorkflowRouteRecord route) {}
