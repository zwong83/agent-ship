package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.domain.model.SchedulingNodeRecord;
import agentship.platform.runtime.domain.repository.AgentTaskRepository;
import agentship.platform.runtime.infrastructure.mapper.AgentTaskMapper;
import agentship.platform.runtime.model.record.AgentArtifactRecord;
import agentship.platform.runtime.model.record.TaskContextRecord;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class AgentTaskRepositoryImpl implements AgentTaskRepository {
    private final AgentTaskMapper statements;

    AgentTaskRepositoryImpl(AgentTaskMapper statements) {
        this.statements = statements;
    }

    @Override
    public boolean claimable(TaskContextRecord context) {
        Boolean open = statements.claimable(new Parameters(execution(context)).with("child", "agent".equals(context.attempt().get("kind"))));
        return Boolean.TRUE.equals(open);
    }

    @Override
    public void pinRevision(TaskContextRecord context) {
        var args = new Parameters(execution(context)).with("revision", context.run().get("current_revision"));
        int pinned = statements.startExecution(args);
        if (pinned == 1) {
            statements.pinRevision(args);
        }
    }

    @Override
    public Map<String, Object> dispatchDetails(UUID task) {
        return statements.dispatchDetails(task);
    }

    @Override
    public List<UUID> dependencies(Map<String, Object> run, Object node) {
        return statements.dependencies(Map.of("workflow", run.get("workflow_id"), "version", run.get("workflow_version"), "node", node));
    }

    @Override
    public List<Map<String, Object>> upstream(TaskContextRecord context) {
        return statements.upstream(Map.of("run", context.runId(), "execution", context.attempt().get("execution_id"))).stream().map(this::artifact).toList();
    }

    @Override
    public List<Map<String, Object>> siblings(TaskContextRecord context) {
        boolean coordinator = "coordinator".equals(context.attempt().get("kind"));
        var args = new Parameters(execution(context)).with("task", context.task())
                .with("coordinator", coordinator);
        return statements.siblings(args).stream().map(this::artifact).toList();
    }

    private Map<String, Object> artifact(AgentArtifactRecord row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", row.id());
        result.put("kind", row.kind());
        result.put("title", row.title());
        result.put("runId", row.runId());
        result.put("nodeId", row.nodeId());
        result.put("wave", row.wave());
        result.put("attemptId", row.attemptId());
        result.put("requirementRevision", row.requirementRevision());
        result.put("mode", row.mode());
        result.put("createdAt", row.createdAt().toInstant().toString());
        result.put("sourceRef", row.sourceRef());
        put(result, "commit", row.commitId());
        put(result, "repositoryId", row.providerRepositoryId());
        put(result, "workBranch", row.workBranch());
        byte[] digest = row.contentDigest();
        if (digest != null) result.put("contentDigest", "sha256:" + HexFormat.of().formatHex(digest));
        return result;
    }

    @Override
    public void pinCheckCandidate(TaskContextRecord context, Map<String, Object> node, Map<String, Object> candidate) {
        var args = new Parameters("run", context.runId()).with("node", node.get("node_id"))
                .with("wave", node.get("wave")).with("revision", node.get("requirement_revision"))
                .with("workflow", context.run().get("workflow_id")).with("version", context.run().get("workflow_version"))
                .with("commit", candidate.get("commit")).with("candidate", candidate.get("version"));
        statements.pinCheckCycle(args);
        statements.pinCheckWave(args);
    }

    @Override
    public Map<String, Object> checkCandidate(TaskContextRecord context, Object node, Object wave) {
        var pinned = statements.checkCandidate(Map.of("run", context.runId(), "node", node, "wave", wave));
        return pinned.isEmpty() ? null : pinned.getFirst();
    }

    @Override
    public void progress(TaskContextRecord context, String thread, String checkpoint) {
        statements.progress(attempt(context).with("checkpoint", checkpoint).with("thread", thread));
    }

    @Override
    public UUID saveArtifact(TaskContextRecord context, String kind, String title, String source, byte[] digest, String commit) {
        Object attemptId = context.attempt().get("attempt_id");
        var run = context.run();
        UUID id = UUID.randomUUID();
        var args = new Parameters(execution(context)).with("id", id).with("run", context.runId())
                .with("task", context.task()).with("attemptId", attemptId)
                .with("revision", context.attempt().get("requirement_revision")).with("kind", kind)
                .with("mode", run.get("mode")).with("title", title).with("source", source)
                .with("digest", digest).with("repository", run.get("repository_id"))
                .with("branch", run.get("work_branch")).with("commit", commit);
        statements.saveArtifact(args);
        return id;
    }

    @Override
    public void recordCheck(TaskContextRecord context, SchedulingNodeRecord node, String outcome, String commit, String version, String reason, UUID artifact) {
        var args = new Parameters("run", context.runId()).with("node", node.id()).with("wave", node.wave())
                .with("workflow", context.run().get("workflow_id")).with("version", context.run().get("workflow_version"))
                .with("revision", node.revision()).with("outcome", outcome).with("commit", commit)
                .with("candidate", version).with("reason", reason).with("artifact", artifact);
        statements.recordCheckCycle(args);
        statements.recordCheckWave(args);
    }

    @Override
    public void skipRepairBranch(TaskContextRecord context, SchedulingNodeRecord node) {
        var args = Map.of("run", context.runId(), "node", node.id(), "workflow", context.run().get("workflow_id"),
                "version", context.run().get("workflow_version"));
        statements.skipRepairBranch(args);
    }

    @Override
    public boolean hasDescription(TaskContextRecord context) {
        Boolean result = statements.hasDescription(execution(context));
        return Boolean.TRUE.equals(result);
    }

    @Override
    public void fail(TaskContextRecord context, String code) {
        statements.fail(attempt(context).with("reason", code));
    }

    @Override
    public void awaitReply(TaskContextRecord context) {
        statements.awaitReply(attempt(context));
    }

    @Override
    public void nodeState(TaskContextRecord context, String state) {
        statements.nodeState(new Parameters(execution(context)).with("state", state));
    }

    private Map<String, Object> execution(TaskContextRecord context) {
        return Map.of("execution", context.attempt().get("execution_id"));
    }

    private Parameters attempt(TaskContextRecord context) {
        return new Parameters("task", context.task()).with("attempt", context.attempt().get("attempt_number"));
    }

    private static void put(Map<String, Object> value, String key, Object field) {
        if (field != null) value.put(key, field);
    }
}
