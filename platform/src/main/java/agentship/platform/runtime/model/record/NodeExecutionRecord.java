package agentship.platform.runtime.model.record;

import java.util.UUID;

public record NodeExecutionRecord(UUID nodeId, String kind, boolean collectRequirements, String agentOrder,
        int stageOrdinal, UUID id, int wave, String state, long requirementRevision, UUID checkNodeId,
        String outcome, String checkOutcome, String cycleState) {}
