package agentship.platform.runtime.application.command;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

public record RunStartCommand(UUID requirementId, long requirementVersion, UUID workflowId, long workflowVersion,
        String workType, String githubNamespace, JsonNode deviceProof) {}
