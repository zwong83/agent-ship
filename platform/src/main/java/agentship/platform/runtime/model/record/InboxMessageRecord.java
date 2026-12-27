package agentship.platform.runtime.model.record;

import java.sql.Timestamp;
import java.util.UUID;

public record InboxMessageRecord(UUID id, UUID taskId, String sessionRef, String kind, UUID questionId,
        Timestamp createdAt, String body, String messageId, long requirementRevision) {}
