package agentship.platform.runtime.application.service.impl;

import agentship.platform.catalog.api.RequirementContentRecord;
import agentship.platform.catalog.api.RequirementEditRepository;
import agentship.platform.runtime.application.port.ChatActionRepository;
import agentship.platform.runtime.application.service.RunChatActionService;
import agentship.platform.runtime.model.record.AppliedChatActionRecord;
import agentship.platform.runtime.model.record.NodeTargetRecord;
import agentship.platform.runtime.model.record.RequirementRevisionRecord;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.RequestFields;
import agentship.platform.web.exception.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** The caller holds the requirement, run and active chat lease locks. */
@Service
public class RunChatActionServiceImpl implements RunChatActionService {
    private final ChatActionRepository store;
    private final RequirementEditRepository requirements;

    RunChatActionServiceImpl(ChatActionRepository store, RequirementEditRepository requirements) {
        this.store = store;
        this.requirements = requirements;
    }

    @Override
    public AppliedChatActionRecord apply(ActorRecord actor, UUID run, Map<String, Object> locked, String action, JsonNode body) {
        if (locked.get("finished_at") != null) throw unavailable("This run has ended.");
        return switch (action) {
            case "message" -> message(actor, run, body);
            case "reply", "cancel-question" -> resolve(actor, run, locked, body, action.equals("reply"));
            case "retry", "skip" -> recoverRole(actor, run, body, action.equals("retry"));
            case "propose-change", "confirm-change", "describe" -> requirement(actor, run, locked, action, body);
            case "rerun" -> rerun(actor, run, locked, body);
            default -> throw unavailable("This operation is not supported for the current run.");
        };
    }

    private AppliedChatActionRecord message(ActorRecord actor, UUID run, JsonNode body) {
        var target = node(run, body);
        String text = RequestFields.text(body, "text", 10_000);
        String role = body.has("targetRoleId") ? RequestFields.text(body, "targetRoleId", 150) : null;
        if (body.has("targetId")) throw ApiException.invalid();
        UUID message = UUID.randomUUID();
        if (!store.send(target, actor.id(), role, text, message)) {
            throw RequestFields.conflict("CHAT_TARGET_UNAVAILABLE", "The designated Agent of this round is temporarily unable to receive messages.");
        }
        return new AppliedChatActionRecord(message, "chat_message", false);
    }

    private AppliedChatActionRecord resolve(ActorRecord actor, UUID run, Map<String, Object> locked, JsonNode body, boolean reply) {
        if (!reply) requireInitiator(actor, locked);
        if (body.has("nodeId") || body.has("wave") || body.has("targetRoleId")) throw ApiException.invalid();
        UUID question = RequestFields.id(body, "targetId");
        String text = reply ? RequestFields.text(body, "text", 10_000) : "Please continue based on the information you have.";
        if (!store.resolve(run, question, actor.id(), reply, text)) {
            throw RequestFields.conflict("QUESTION_UNAVAILABLE", "The issue has been handled or is no longer handleable.");
        }
        return new AppliedChatActionRecord(question, "agent_question", true);
    }

    private AppliedChatActionRecord recoverRole(ActorRecord actor, UUID run, JsonNode body, boolean retry) {
        UUID task = RequestFields.id(body, "targetId");
        var role = store.failedRole(run, task);
        if (role == null) throw unavailable("The character has no failed attempts to handle.");
        long current = ((Number) role.get("current_attempt")).longValue();
        if (body.has("expectedAttemptNumber") && RequestFields.number(body, "expectedAttemptNumber", 1, Integer.MAX_VALUE) != current) {
            throw RequestFields.conflict("STALE_ATTEMPT", "The role attempt has changed, please refresh and try again.");
        }
        UUID attempt = (UUID) role.get("attempt_id");
        if (retry) {
            attempt = UUID.randomUUID();
            store.retryRole(task, current, attempt);
        } else {
            if (!"agent".equals(role.get("kind"))) throw unavailable("The coordination role must deliver the end product and cannot be skipped.");
            store.skipRole(task, current, actor.id());
        }
        store.resumeExecution((UUID) role.get("execution_id"));
        return new AppliedChatActionRecord(attempt, "task_attempt", true);
    }

    private AppliedChatActionRecord requirement(ActorRecord actor, UUID run, Map<String, Object> locked, String action, JsonNode body) {
        long revision = RequestFields.number(body, "expectedRequirementRevision", 1, Long.MAX_VALUE);
        long source = RequestFields.number(body, "expectedSourceRequirementVersion", 1, Long.MAX_VALUE);
        var node = node(run, body);
        var current = store.activeRequirement(node);
        if (current == null) throw unavailable("There are currently no demand nodes that can be modified.");
        if (revision != ((Number) current.get("current_revision")).longValue()
                || source != ((Number) current.get("source_version")).longValue()) throw staleRequirement();
        var target = new RequirementRevisionRecord(node, actor.id(), (UUID) locked.get("requirement_id"), revision, source,
                (UUID) current.get("execution_id"));
        if (action.equals("confirm-change")) {
            requireSourceOwner(actor, locked);
            UUID proposal = RequestFields.id(body, "targetId");
            var candidate = store.proposal(target, proposal);
            if (candidate == null) throw staleRequirement();
            applyRequirement(target, candidate);
            store.confirmProposal(target, proposal);
            store.rejectStaleProposals(target);
            return new AppliedChatActionRecord(proposal, "requirement_change", true);
        }
        if (action.equals("describe")) {
            requireSourceOwner(actor, locked);
            applyRequirement(target, new RequirementContentRecord((String) current.get("source_title"), (String) current.get("source_name_key"),
                    RequestFields.text(body, "text", 10_000).strip()));
            store.rejectStaleProposals(target);
            return new AppliedChatActionRecord(target.execution(), "node_execution", true);
        }
        JsonNode input = body.get("proposedRequirement");
        if (input == null || !input.isObject() || input.size() != 2 || !input.has("description")) throw ApiException.invalid();
        String title = RequestFields.text(input, "title", 120).strip();
        JsonNode descriptionInput = input.get("description");
        String description = null;
        if (!descriptionInput.isNull()) {
            if (!descriptionInput.isTextual() || descriptionInput.textValue().length() > 10_000
                    || descriptionInput.textValue().indexOf(0) >= 0) throw ApiException.invalid();
            String stripped = descriptionInput.textValue().strip();
            if (!stripped.isBlank()) description = stripped;
        }
        UUID proposal = UUID.randomUUID();
        store.addProposal(target, proposal, new RequirementContentRecord(title, normalize(title), description));
        return new AppliedChatActionRecord(proposal, "requirement_change", false);
    }

    private void applyRequirement(RequirementRevisionRecord target, RequirementContentRecord content) {
        requirements.revise(target.requirement(), content);
        store.recordRevision(target, content);
    }

    private AppliedChatActionRecord rerun(ActorRecord actor, UUID run, Map<String, Object> locked, JsonNode body) {
        requireInitiator(actor, locked);
        var target = node(run, body);
        if (!store.canRerun(target)) throw unavailable("This node or its downstream already has execution results that cannot be safely replaced.");
        store.rerun(target);
        return new AppliedChatActionRecord(target.node(), "workflow_node", true);
    }

    private static NodeTargetRecord node(UUID run, JsonNode body) {
        return new NodeTargetRecord(run, RequestFields.id(body, "nodeId"),
                RequestFields.number(body, "wave", 1, Integer.MAX_VALUE));
    }

    private static String normalize(String title) {
        String value = Normalizer.normalize(title, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
        if (value.isBlank()) throw ApiException.invalid();
        return value;
    }

    private static void requireSourceOwner(ActorRecord actor, Map<String, Object> locked) {
        requireInitiator(actor, locked);
        if (!actor.id().equals(locked.get("current_owner"))) throw new ApiException(403, "FORBIDDEN", "The person responsible for the requirement has changed and the original requirement cannot be modified.");
    }

    private static void requireInitiator(ActorRecord actor, Map<String, Object> locked) {
        if (!actor.id().equals(locked.get("initiator_id"))) throw new ApiException(403, "FORBIDDEN", "This operation is only allowed for running initiators.");
    }

    private static ApiException staleRequirement() {
        return RequestFields.conflict("STALE_VERSION", "The required version has changed, please refresh and reconfirm.");
    }

    private static ApiException unavailable(String message) {
        return RequestFields.conflict("ACTION_NOT_ALLOWED", message);
    }
}
