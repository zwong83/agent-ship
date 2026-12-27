package agentship.platform.runtime.application.service;

import agentship.platform.runtime.model.record.AppliedChatActionRecord;
import agentship.platform.shared.model.record.ActorRecord;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;

public interface RunChatActionService {
    AppliedChatActionRecord apply(ActorRecord actor, UUID run, Map<String, Object> locked, String action, JsonNode body);
}
