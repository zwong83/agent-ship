package agentship.platform.catalog.domain.model;

import java.util.List;
import java.util.UUID;

public record WorkflowStageRecord(UUID id, String name, List<WorkflowNodeRecord> nodes) {}
