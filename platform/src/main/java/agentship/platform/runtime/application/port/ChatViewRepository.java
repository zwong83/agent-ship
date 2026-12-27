package agentship.platform.runtime.application.port;

import agentship.platform.shared.model.record.ActorRecord;
import java.util.Map;
import java.util.UUID;

public interface ChatViewRepository {
    Map<String, Object> read(ActorRecord actor, UUID run, String lease, String cursor, Integer size);
}
