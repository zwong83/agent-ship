package agentship.platform.runtime.application.service;

import agentship.platform.runtime.api.RunDetailsQuery;
import agentship.platform.runtime.api.RunDetailsRecord;
import agentship.platform.shared.model.record.ActorRecord;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;

public interface RunService extends RunDetailsQuery {
    Map<String,Object> start(ActorRecord actor, JsonNode body, String key, String origin, String requestId);

    Map<String,Object> list(ActorRecord actor,UUID project,String query,String cursor,Integer pageSize);

    RunDetailsRecord detail(ActorRecord actor,UUID id);

    Map<String,Object> events(ActorRecord actor,UUID id,String cursor,Integer pageSize);
}
