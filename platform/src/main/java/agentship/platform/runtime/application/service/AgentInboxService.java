package agentship.platform.runtime.application.service;

import agentship.platform.runtime.model.record.TaskContextRecord;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface AgentInboxService {
    List<Map<String, Object>> pending(TaskContextRecord context);

    void acknowledge(TaskContextRecord context, JsonNode result);

    boolean alreadyReplied(TaskContextRecord context, String session, UUID inbox);

    void unresolvedPending(TaskContextRecord context);

    void recordQuestion(TaskContextRecord context, UUID event, String session, String body);

    void recordMessage(TaskContextRecord context, UUID event, UUID reply, String body);
}
