package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.runtime.domain.repository.AgentInboxRepository;
import agentship.platform.runtime.infrastructure.entity.AgentQuestionDO;
import agentship.platform.runtime.infrastructure.entity.ChatMessageDO;
import agentship.platform.runtime.infrastructure.mapper.AgentInboxMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class AgentInboxRepositoryImpl implements AgentInboxRepository {
    private final AgentInboxMapper statements;

    AgentInboxRepositoryImpl(AgentInboxMapper statements) {
        this.statements = statements;
    }

    @Override
    public List<Map<String, Object>> pending(UUID run, UUID task, String session) {
        return statements.pending(run, task, session).stream().map(row -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.id()); item.put("taskId", row.taskId());
            item.put("sessionRef", row.sessionRef()); item.put("kind", row.kind());
            item.put("text", row.body()); item.put("createdAt", row.createdAt().toInstant().toString());
            item.put("requirementRevision", row.requirementRevision());
            UUID question = row.questionId();
            if (question != null) item.put("questionId", question);
            String message = row.messageId();
            if (message != null) item.put("chatMessageId", message);
            return item;
        }).toList();
    }

    @Override
    public int updateDelivery(UUID run, UUID task, String session, List<UUID> ids, String status) {
        int changed = statements.updateDelivery(run, task, session, ids, status);
        return changed;
    }

    @Override
    public boolean delivered(UUID run, UUID task, String session, UUID inbox) {
        var args = Map.of("run", run, "task", task, "session", session, "id", inbox);
        return Boolean.TRUE.equals(statements.delivered(args));
    }

    @Override
    public boolean replied(UUID run, UUID task, UUID inbox) {
        var args = Map.of("run", run, "task", task, "id", inbox);
        return Boolean.TRUE.equals(statements.replied(args));
    }

    @Override
    public void markUnknown(UUID run, UUID task, String session) {
        statements.markUnknown(run, task, session);
    }

    @Override
    public void recordQuestion(UUID run, UUID task, UUID attempt, UUID event, String session, String body) {
        statements.recordQuestion(new AgentQuestionDO(UUID.randomUUID(), run, task, attempt, event, session, body));
    }

    @Override
    public void recordMessage(UUID run, UUID task, UUID event, UUID reply, String body) {
        statements.recordMessage(new ChatMessageDO(UUID.randomUUID(), run, task, event, body, reply));
    }
}
