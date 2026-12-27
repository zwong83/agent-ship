package agentship.platform.runtime.application.service;

import agentship.platform.shared.model.record.ActorRecord;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;

public interface RunOperatorService {
    Map<String, Object> lease(ActorRecord actor, UUID run, JsonNode body, String sessionToken);

    Map<String, Object> targets(ActorRecord actor, UUID run);

    Map<String, Object> action(ActorRecord actor, UUID run, JsonNode body, String key, String sessionToken, String requestId);

    Map<String, Object> chat(ActorRecord actor, UUID run, UUID tab, long epoch, String proof, String sessionToken,
                                   String cursor, Integer pageSize);

    Map<String, Object> access(ActorRecord actor, UUID run);

    Map<String, Object> changeAccess(ActorRecord actor, UUID run, JsonNode body, String key, String requestId);
}
