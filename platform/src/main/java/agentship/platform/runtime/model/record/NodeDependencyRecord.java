package agentship.platform.runtime.model.record;

import java.util.UUID;

public record NodeDependencyRecord(UUID nodeId, UUID prerequisiteNodeId) {}
