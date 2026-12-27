package agentship.platform.runtime.application.service;

import agentship.platform.runtime.api.RunDetailsRecord;
import agentship.platform.shared.model.record.ActorRecord;
import java.util.Map;
import java.util.UUID;

public interface RunReadService {
    Map<String,Object> list(ActorRecord actor,UUID project,String query,String cursor,Integer requestedSize);

    RunDetailsRecord detail(ActorRecord actor,UUID id);

    Map<String,Object> events(ActorRecord actor, UUID id, String cursor, Integer size);
}
