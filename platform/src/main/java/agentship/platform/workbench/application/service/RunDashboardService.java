package agentship.platform.workbench.application.service;

import agentship.platform.shared.model.record.ActorRecord;
import java.util.Map;
import java.util.UUID;

public interface RunDashboardService {
    Map<String, Object> read(ActorRecord actor, UUID run);
}
