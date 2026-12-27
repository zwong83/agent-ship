package agentship.platform.catalog.infrastructure.entity;

import java.util.UUID;

public record WorkflowNodeDO(UUID nodeId, UUID stageId, String name, String kind, String purpose,
        String agentOrder, boolean collectRequirements) {}
