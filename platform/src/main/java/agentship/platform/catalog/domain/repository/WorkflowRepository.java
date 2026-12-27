package agentship.platform.catalog.domain.repository;

import agentship.platform.catalog.domain.model.WorkflowGraphRecord;
import agentship.platform.shared.model.record.ActorRecord;
import java.util.UUID;

public interface WorkflowRepository {
    void save(UUID workflowId, WorkflowGraphRecord graph, ActorRecord actor);

    WorkflowGraphRecord read(UUID workflow, Long version);
}
