package agentship.platform.catalog.model.record;

import java.util.UUID;

public record ConfigDetailRecord(UUID id, UUID owner, long version, String name, String sortName, UUID project,
        String description, String provider, String repositoryId, String repositoryName, UUID agentId,
        String roleKey, String agentName, String agentSortName, String instruction, String skillRef,
        String workspaceAccess, boolean deputy, boolean formerDeputy, Long workflowVersion) {}
