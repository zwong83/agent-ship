package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.catalog.api.RequirementContentRecord;
import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.application.port.ChatActionRepository;
import agentship.platform.runtime.infrastructure.mapper.ChatActionMapper;
import agentship.platform.runtime.model.record.NodeTargetRecord;
import agentship.platform.runtime.model.record.RequirementRevisionRecord;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class ChatActionRepositoryImpl implements ChatActionRepository {
    private final ChatActionMapper statements;

    ChatActionRepositoryImpl(ChatActionMapper statements) {
        this.statements = statements;
    }

    @Override
    public boolean send(NodeTargetRecord node, UUID actor, String role, String text, UUID message) {
        var args = args(node).with("actor", actor).with("role", role).with("text", text)
                .with("message", message).with("inbox", UUID.randomUUID());
        var destinations = statements.send(args);
        return destinations.size() == 1;
    }

    @Override
    public boolean resolve(UUID run, UUID question, UUID actor, boolean reply, String text) {
        var args = new Parameters("run", run).with("question", question).with("actor", actor)
                .with("action", reply ? "reply" : "cancel").with("answer", reply ? text : null)
                .with("kind", reply ? "answer" : "continue_without_answer").with("text", text)
                .with("inbox", UUID.randomUUID());
        var changed = statements.resolve(args);
        return changed.size() == 1;
    }

    @Override
    public Map<String, Object> failedRole(UUID run, UUID task) {
        var roles = statements.failedRole(run, task);
        return roles.size() == 1 ? roles.getFirst() : null;
    }

    @Override
    public void retryRole(UUID task, long attemptNumber, UUID nextAttempt) {
        var args = Map.of("task", task, "current", attemptNumber, "attempt", nextAttempt);
        statements.cancelInbox(args);
        statements.retryRole(args);
        statements.insertAttempt(args);
    }

    @Override
    public void skipRole(UUID task, long attemptNumber, UUID actor) {
        var args = Map.of("task", task, "current", attemptNumber, "actor", actor);
        statements.skipRole(args);
    }

    @Override
    public void resumeExecution(UUID execution) {
        statements.resumeExecution(execution);
    }

    @Override
    public Map<String, Object> activeRequirement(NodeTargetRecord node) {
        var rows = statements.activeRequirement(args(node));
        return rows.size() == 1 ? rows.getFirst() : null;
    }

    @Override
    public RequirementContentRecord proposal(RequirementRevisionRecord revision, UUID proposal) {
        var args = args(revision).with("proposal", proposal);
        var proposals = statements.proposal(args);
        if (proposals.size() != 1) return null;
        var row = proposals.getFirst();
        return new RequirementContentRecord((String) row.get("proposed_title"), (String) row.get("proposed_name_key"),
                (String) row.get("proposed_description"));
    }

    @Override
    public void addProposal(RequirementRevisionRecord revision, UUID proposal, RequirementContentRecord content) {
        var args = args(revision).with("proposal", proposal).with("title", content.title())
                .with("nameKey", content.nameKey()).with("description", content.description());
        statements.addProposal(args);
    }

    @Override
    public void confirmProposal(RequirementRevisionRecord revision, UUID proposal) {
        var args = args(revision).with("proposal", proposal);
        statements.confirmProposal(args);
    }

    @Override
    public void recordRevision(RequirementRevisionRecord revision, RequirementContentRecord content) {
        var args = args(revision).with("title", content.title()).with("description", content.description());
        statements.recordRevision(args);
        statements.updateRun(args);
        // If the coordinator already supplied the output but awaited a missing description, the entered description unblocks it.
        if (content.description() != null) statements.completeExecution(args);
    }

    @Override
    public void rejectStaleProposals(RequirementRevisionRecord revision) {
        statements.rejectStaleProposals(args(revision));
    }

    @Override
    public boolean canRerun(NodeTargetRecord node) {
        return statements.canRerun(args(node)).size() == 1;
    }

    @Override
    public void rerun(NodeTargetRecord node) {
        var args = args(node).with("id", UUID.randomUUID());
        statements.blockDescendants(args);
        statements.rerun(args);
    }

    private static Parameters args(NodeTargetRecord node) {
        return new Parameters("run", node.run()).with("node", node.node()).with("wave", node.wave());
    }

    private static Parameters args(RequirementRevisionRecord revision) {
        return args(revision.node()).with("actor", revision.actor()).with("requirement", revision.requirement())
                .with("revision", revision.revision()).with("source", revision.sourceVersion())
                .with("execution", revision.execution()).with("next", revision.next());
    }
}
