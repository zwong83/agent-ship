package agentship.platform.catalog.infrastructure.entity;

import java.util.UUID;

public record WorkflowRouteDO(UUID nodeId, UUID checkNodeId, String outcome) {}
