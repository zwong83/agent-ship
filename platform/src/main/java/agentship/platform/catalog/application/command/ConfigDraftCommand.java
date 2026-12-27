package agentship.platform.catalog.application.command;

import agentship.platform.catalog.domain.model.WorkflowGraphRecord;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

public record ConfigDraftCommand(String name, long version, UUID project, String description, String roleKey,
        String skillRef, @JsonInclude(JsonInclude.Include.NON_NULL) String workspaceAccess,
        @JsonInclude(JsonInclude.Include.NON_NULL) WorkflowGraphRecord workflow) {}
