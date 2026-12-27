package agentship.platform.runtime.infrastructure.entity;

import java.util.UUID;

public record GitCompletionDO(UUID repository, String base, String work, String commit, String defaultBranch,
        UUID run) {}
