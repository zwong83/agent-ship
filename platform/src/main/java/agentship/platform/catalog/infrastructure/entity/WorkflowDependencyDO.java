package agentship.platform.catalog.infrastructure.entity;

import java.util.UUID;

public record WorkflowDependencyDO(UUID nodeId, UUID prerequisiteNodeId) {}
