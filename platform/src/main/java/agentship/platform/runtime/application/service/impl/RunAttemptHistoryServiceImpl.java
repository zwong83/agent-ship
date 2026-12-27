package agentship.platform.runtime.application.service.impl;

import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.application.port.RunAttemptHistoryRepository;
import agentship.platform.runtime.application.query.AgentRunStatus;
import agentship.platform.runtime.application.query.GitStatusMessages;
import agentship.platform.runtime.application.query.RunCursor;
import agentship.platform.runtime.application.service.RunAttemptHistoryService;
import agentship.platform.runtime.model.record.AttemptArtifactRecord;
import agentship.platform.runtime.model.record.RunCursorPositionRecord;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.exception.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RunAttemptHistoryServiceImpl implements RunAttemptHistoryService {
    private final RunAttemptHistoryRepository repository;
    private final RunCursor cursors;

    RunAttemptHistoryServiceImpl(RunAttemptHistoryRepository repository, RunCursor cursors) {
        this.repository = repository;
        this.cursors = cursors;
    }

    @Override
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String, Object> read(ActorRecord actor, UUID run, UUID node, UUID task, String cursor, Integer requestedSize) {
        int size = pageSize(requestedSize);
        var args = requireVisibleRun(actor, run).with("node", node).with("task", task).with("limit", size + 1);
        String scope = "attempts|" + actor.id() + "|" + run + "|" + node + "|" + task;
        var after = cursors.decode(cursor, scope);
        if (after != null) args.with("afterTask", after.id()).with("afterAttempt", Integer.parseInt(after.name()));
        var rows = repository.attempts(args).stream().map(row -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("taskId", row.taskId()); item.put("attemptId", row.attemptId());
            item.put("attemptNumber", row.attemptNumber()); item.put("kind", row.kind()); item.put("state", row.state());
            item.put("inputRequirementRevision", row.inputRevision());
            item.put("basedOnOlderRequirementRevision", row.oldRevision());
            put(item, "nodeId", row.nodeId()); put(item, "wave", row.wave());
            put(item, "roleId", row.roleKey()); put(item, "roleDisplayName", row.displayName());
            String reason = row.reasonCode();
            put(item, "reasonCode", reason);
            if (reason != null) put(item, "reason", "git".equals(row.kind())
                    ? GitStatusMessages.message(reason) : AgentRunStatus.message(reason));
            put(item, "disposition", row.disposition());
            item.put("artifactIds", Arrays.asList(row.artifactIds()));
            return item;
        }).toList();
        var page = rows.size() > size ? rows.subList(0, size) : rows;
        String next = null;
        if (rows.size() > size) {
            var last = page.getLast();
            next = cursors.encode(scope, new RunCursorPositionRecord(last.get("attemptNumber").toString(), (UUID) last.get("taskId")));
        }
        addOperatorActions(page, args);
        return page(page, next);
    }

    private void addOperatorActions(List<Map<String, Object>> page, Parameters args) {
        if (page.isEmpty()) return;
        var ids = page.stream().map(row -> (UUID) row.get("attemptId")).toList();
        Map<UUID, List<Map<String, Object>>> byAttempt = new LinkedHashMap<>();
        repository.operatorActions(args.with("attempts", ids)).forEach(row -> {
            var actions = byAttempt.computeIfAbsent(row.attemptId(), id -> new ArrayList<>());
            actions.add(Map.of("action", row.action(), "operatorDisplayName", row.displayName(),
                    "operatedAt", row.operatedAt().toInstant().toString()));
        });
        page.forEach(row -> put(row, "operatorActions", byAttempt.get(row.get("attemptId"))));
    }

    @Override
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String, Object> readArtifacts(ActorRecord actor, UUID run, String cursor, Integer requestedSize) {
        int size = pageSize(requestedSize);
        var args = requireVisibleRun(actor, run).with("limit", size + 1);
        String scope = "artifacts|" + actor.id() + "|" + run;
        var after = cursors.decode(cursor, scope);
        if (after != null) args.with("afterTime", Timestamp.from(Instant.parse(after.name()))).with("afterId", after.id());
        var rows = repository.artifacts(args).stream().map(RunAttemptHistoryServiceImpl::artifactReference).toList();
        var page = rows.size() > size ? rows.subList(0, size) : rows;
        String next = null;
        if (rows.size() > size) {
            var last = page.getLast();
            next = cursors.encode(scope, new RunCursorPositionRecord((String) last.get("createdAt"), (UUID) last.get("id")));
        }
        return page(page, next);
    }

    @Override
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String, Object> readArtifact(ActorRecord actor, UUID run, UUID artifact) {
        var args = requireVisibleRun(actor, run).with("artifact", artifact);
        var rows = repository.artifact(args).stream().map(RunAttemptHistoryServiceImpl::artifactReference).toList();
        if (rows.isEmpty()) throw new ApiException(404, "NOT_FOUND", "Product does not exist or does not have access rights.");
        var reference = rows.getFirst();
        return Map.of("reference", reference, "title", reference.get("title"));
    }

    private static Map<String, Object> artifactReference(AttemptArtifactRecord row) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", row.id()); item.put("kind", row.kind());
        item.put("runId", row.runId()); item.put("nodeId", row.nodeId());
        item.put("wave", row.wave()); item.put("attemptId", row.attemptId());
        item.put("requirementRevision", row.requirementRevision()); item.put("mode", row.mode());
        item.put("createdAt", row.createdAt().toInstant().toString());
        item.put("title", row.title()); item.put("sourceRef", row.sourceRef());
        put(item, "repositoryId", row.providerRepositoryId()); put(item, "workBranch", row.workBranch());
        put(item, "commit", row.commitId()); put(item, "candidateRef", row.candidateRef());
        put(item, "testOutcome", row.testOutcome());
        byte[] digest = row.contentDigest();
        if (digest != null) item.put("contentDigest", "sha256:" + HexFormat.of().formatHex(digest));
        return item;
    }

    private Parameters requireVisibleRun(ActorRecord actor, UUID run) {
        var args = new Parameters("actor", actor.id()).with("session", actor.sessionId()).with("run", run);
        if (!Boolean.TRUE.equals(repository.activeSession(args))) {
            throw ApiException.unauthenticated();
        }
        Boolean visible = repository.visibleRun(args);
        if (!Boolean.TRUE.equals(visible)) throw new ApiException(404, "NOT_FOUND", "Run does not exist or does not have access rights.");
        return args;
    }

    private static int pageSize(Integer requested) {
        int size = requested == null ? 50 : requested;
        if (size < 1 || size > 100) throw ApiException.invalid();
        return size;
    }

    private static Map<String, Object> page(List<Map<String, Object>> items, String next) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("items", items); response.put("nextCursor", next);
        return response;
    }

    private static void put(Map<String, Object> item, String key, Object value) { if (value != null) item.put(key, value); }
}
