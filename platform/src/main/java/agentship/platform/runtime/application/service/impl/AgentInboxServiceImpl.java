package agentship.platform.runtime.application.service.impl;

import agentship.platform.runtime.application.service.AgentInboxService;
import agentship.platform.runtime.domain.repository.AgentInboxRepository;
import agentship.platform.runtime.model.record.TaskContextRecord;
import agentship.platform.web.RequestFields;
import agentship.platform.web.exception.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class AgentInboxServiceImpl implements AgentInboxService {
    private final AgentInboxRepository store;

    AgentInboxServiceImpl(AgentInboxRepository store) { this.store = store; }

    @Override
    public List<Map<String, Object>> pending(TaskContextRecord context) {
        Object session = context.attempt().get("session_ref");
        if (session == null) return List.of();
        return store.pending(context.runId(), context.task(), (String) session);
    }

    @Override
    public void acknowledge(TaskContextRecord context, JsonNode result) {
        List<UUID> delivered = identifiers(result, "deliveredInboxIds");
        List<UUID> unknown = identifiers(result, "unknownInboxIds");
        if (delivered.isEmpty() && unknown.isEmpty()) return;
        Set<UUID> overlap = new HashSet<>(delivered);
        if (unknown.stream().anyMatch(overlap::contains)) throw ApiException.invalid();
        Object session = context.attempt().get("session_ref");
        if (session == null || result.has("threadId") && !session.equals(result.path("threadId").asText())) throw mismatched();
        if (!delivered.isEmpty()) update(context, session, delivered, "delivered");
        if (!unknown.isEmpty()) update(context, session, unknown, "unknown");
    }

    private void update(TaskContextRecord context, Object session, List<UUID> ids, String status) {
        int changed = store.updateDelivery(context.runId(), context.task(), (String) session, ids, status);
        if (changed != ids.size()) throw mismatched();
    }

    @Override
    public boolean alreadyReplied(TaskContextRecord context, String session, UUID inbox) {
        if (!store.delivered(context.runId(), context.task(), session, inbox)) throw mismatched();
        return store.replied(context.runId(), context.task(), inbox);
    }

    @Override
    public void unresolvedPending(TaskContextRecord context) {
        Object session = context.attempt().get("session_ref");
        if (session == null) return;
        store.markUnknown(context.runId(), context.task(), (String) session);
    }

    @Override
    public void recordQuestion(TaskContextRecord context, UUID event, String session, String body) {
        store.recordQuestion(context.runId(), context.task(), (UUID) context.attempt().get("attempt_id"), event, session, body);
    }

    @Override
    public void recordMessage(TaskContextRecord context, UUID event, UUID reply, String body) {
        store.recordMessage(context.runId(), context.task(), event, reply, body);
    }

    private static List<UUID> identifiers(JsonNode result, String field) {
        if (!result.has(field)) return List.of();
        JsonNode entries = result.get(field);
        if (!entries.isArray() || entries.size() > 64) throw ApiException.invalid();
        List<UUID> ids = new ArrayList<>();
        for (JsonNode entry : entries) {
            if (!entry.isTextual()) throw ApiException.invalid();
            try {
                UUID value = UUID.fromString(entry.textValue());
                if (!value.toString().equalsIgnoreCase(entry.textValue()) || ids.contains(value)) throw ApiException.invalid();
                ids.add(value);
            } catch (IllegalArgumentException invalid) { throw ApiException.invalid(); }
        }
        return ids;
    }

    private static ApiException mismatched() {
        return RequestFields.conflict("INBOX_SCOPE_MISMATCH", "The message does not belong to the current role session.");
    }
}
