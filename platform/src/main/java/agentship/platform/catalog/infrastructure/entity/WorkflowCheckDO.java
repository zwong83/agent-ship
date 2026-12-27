package agentship.platform.catalog.infrastructure.entity;

import java.util.UUID;

public record WorkflowCheckDO(UUID checkNodeId, UUID passEntryNodeId, UUID repairEntryNodeId,
        int automaticRepairLimit) {}
