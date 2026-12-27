package agentship.platform.catalog.infrastructure.repository.impl;

import agentship.platform.catalog.api.RequirementLinkRepository;
import agentship.platform.catalog.infrastructure.mapper.RequirementLinkMapper;
import agentship.platform.web.exception.ApiException;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class RequirementLinkRepositoryImpl implements RequirementLinkRepository {
    private final RequirementLinkMapper statements;

    RequirementLinkRepositoryImpl(RequirementLinkMapper statements) {
        this.statements = statements;
    }

    @Override
    public void associate(UUID requirement, UUID repository) {
        UUID existing = statements.currentRepository(requirement);
        if (existing != null && !existing.equals(repository)) {
            throw new ApiException(409, "GIT_TARGET_CONFLICT", "The requirement has been associated with other warehouses, please confirm manually.");
        }
        if (existing == null) {
            statements.associate(repository, requirement);
            statements.bumpVersion(requirement);
        }
    }
}
