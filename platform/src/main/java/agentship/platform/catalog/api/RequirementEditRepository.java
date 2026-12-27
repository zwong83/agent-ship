package agentship.platform.catalog.api;

import java.util.UUID;

public interface RequirementEditRepository {
    /** Updates the requirement and its configuration version under the existing requirement lock. */
    void revise(UUID requirement, RequirementContentRecord content);
}
