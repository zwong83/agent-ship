package agentship.platform.runtime.api;

import java.util.UUID;

public record ArchiveRunRecord(UUID id, UUID requirementId, UUID deviceId, UUID currentOwner, UUID initiator,
        String state, String mode, String repositoryName, String repositoryId, String baseCommit) {}
