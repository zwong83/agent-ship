package agentship.platform.catalog.model.record;

import java.util.UUID;

public record WorkflowRoleRecord(UUID nodeId, UUID agentId, String role) {}
