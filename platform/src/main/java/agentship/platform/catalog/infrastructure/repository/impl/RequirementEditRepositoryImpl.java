package agentship.platform.catalog.infrastructure.repository.impl;

import agentship.platform.catalog.api.RequirementContentRecord;
import agentship.platform.catalog.api.RequirementEditRepository;
import agentship.platform.catalog.infrastructure.mapper.RequirementEditMapper;
import agentship.platform.persistence.Parameters;
import agentship.platform.web.exception.ApiException;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
public class RequirementEditRepositoryImpl implements RequirementEditRepository {
    private final RequirementEditMapper statements;

    RequirementEditRepositoryImpl(RequirementEditMapper statements) {
        this.statements = statements;
    }

    @Override
    public void revise(UUID requirement, RequirementContentRecord content) {
        var args = new Parameters("requirement", requirement).with("title", content.title())
                .with("nameKey", content.nameKey()).with("description", content.description());
        try {
            statements.revise(args);
        } catch (DuplicateKeyException duplicate) {
            throw new ApiException(409, "REQUIREMENT_EXISTS", "There is already a request with the same name, please use another name.");
        }
        statements.bumpVersion(args);
    }
}
