package agentship.platform.runtime.application.service;

import agentship.platform.runtime.model.record.TaskContextRecord;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface AgentJobService {
    List<Map<String, Object>> inbox(TaskContextRecord context);

    boolean claimable(TaskContextRecord context);

    Map<String, Object> dispatch(TaskContextRecord context, long epoch, Instant deadline);

    void event(TaskContextRecord context, String type, JsonNode result, UUID eventId);
}
