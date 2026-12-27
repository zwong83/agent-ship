package agentship.platform.runtime.application.service;

import agentship.platform.shared.model.record.ActorRecord;
import java.util.Map;
import java.util.UUID;

public interface RunAttemptHistoryService {
    Map<String, Object> read(ActorRecord actor, UUID run, UUID node, UUID task, String cursor, Integer requestedSize);

    Map<String, Object> readArtifacts(ActorRecord actor, UUID run, String cursor, Integer requestedSize);

    Map<String, Object> readArtifact(ActorRecord actor, UUID run, UUID artifact);
}
