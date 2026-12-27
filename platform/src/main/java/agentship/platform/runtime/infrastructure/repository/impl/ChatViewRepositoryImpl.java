package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.identity.api.Tokens;
import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.application.port.ChatViewRepository;
import agentship.platform.runtime.application.query.AgentRunStatus;
import agentship.platform.runtime.infrastructure.mapper.ChatViewMapper;
import agentship.platform.runtime.model.record.ChatNodeRecord;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.exception.ApiException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** Chat projection is only called after checking the current browser lease. */
@Repository
public class ChatViewRepositoryImpl implements ChatViewRepository {
    private final ChatViewMapper statements;

    ChatViewRepositoryImpl(ChatViewMapper statements) { this.statements = statements; }

    @Override
    public Map<String, Object> read(ActorRecord actor, UUID run, String lease, String cursor, Integer size) {
        int pageSize = size == null ? 50 : size;
        if (pageSize < 1 || pageSize > 100) throw ApiException.invalid();
        long before = cursor == null ? Long.MAX_VALUE : decode(lease, cursor);
        var args = new Parameters("run", run).with("actor", actor.id()).with("before", before)
                .with("limit", pageSize + 1);
        var state = statements.run(args);
        boolean initiator = actor.id().equals(state.get("initiator_id"));
        boolean live = state.get("finished_at") == null;
        boolean canConfirm = initiator && actor.id().equals(state.get("owner_id"));
        var rows = statements.messages(args);
        var page = rows.size() > pageSize ? rows.subList(0, pageSize) : rows;
        String next = rows.size() > pageSize ? encode(lease, ((Number) page.getLast().get("accepted_ordinal")).longValue()) : null;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("messages", page.reversed().stream().map(this::message).toList());
        result.put("nextCursor", next);
        result.put("questions", questions(args, initiator, live));
        result.put("targets", live ? targets(args) : List.of());
        result.put("changes", changes(args, canConfirm && live));
        result.put("failedRoles", failedRoles(args));
        result.put("requirements", requirements(args, canConfirm));
        result.put("rerunTargets", initiator ? reruns(args) : List.of());
        result.put("deviceOnline", state.get("device_online"));
        result.put("runState", state.get("state"));
        List<String> allowed = new ArrayList<>(List.of("view"));
        if (live) allowed.addAll(List.of("message", "reply", "propose-change", "retry", "skip"));
        if (live && initiator) allowed.addAll(List.of("cancel-question", "rerun"));
        if (live && canConfirm) allowed.addAll(List.of("describe", "confirm-change"));
        result.put("allowedActions", allowed);
        return result;
    }

    private Map<String, Object> message(Map<String, Object> row) {
        Map<String, Object> message = new LinkedHashMap<>();
        boolean agent = row.get("actor_task_id") != null;
        String type = (String) row.get("message_type");
        message.put("id", row.get("id"));
        message.put("type", type);
        message.put("text", row.get("body"));
        message.put("createdAt", time(row.get("created_at")));
        message.put("direction", type.equals("system") ? "system" : agent
                ? row.get("target_task_id") == null ? "agent_to_user" : "agent_to_agent" : "user_to_agent");
        put(message, "senderLabel", row.get("sender_label"));
        put(message, "senderRoleId", row.get("sender_role"));
        put(message, "targetRoleId", row.get("target_role"));
        put(message, "nodeId", row.get("node_id"));
        put(message, "wave", row.get("wave"));
        put(message, "deliveryState", row.get("delivery_state"));
        put(message, "inReplyToMessageId", row.get("reply_message_id"));
        return message;
    }

    private List<Map<String, Object>> questions(Parameters args, boolean initiator, boolean live) {
        return statements.questions(args).stream().map(row -> {
            Map<String, Object> question = new LinkedHashMap<>();
            question.put("id", row.get("id")); question.put("taskId", row.get("task_id"));
            question.put("roleId", row.get("role_key")); question.put("roleDisplayName", row.get("display_name"));
            question.put("nodeId", row.get("node_id")); question.put("wave", row.get("wave"));
            question.put("text", row.get("body")); question.put("createdAt", time(row.get("created_at")));
            String action = (String) row.get("action");
            question.put("state", action == null ? "waiting" : action.equals("reply") ? "answered" : "canceled");
            boolean answerable = live && action == null && Boolean.TRUE.equals(row.get("answerable"));
            question.put("canReply", answerable); question.put("canCancel", answerable && initiator);
            put(question, "answer", row.get("answer")); put(question, "deliveryState", row.get("delivery_state"));
            return question;
        }).toList();
    }

    private List<Map<String, Object>> targets(Parameters args) {
        var rows = statements.targets(args);

        Map<UUID, ChatNodeRecord> nodes = new LinkedHashMap<>();
        for (var row : rows) {
            var node = nodes.computeIfAbsent((UUID) row.get("node_id"), id -> {
                Map<String, Object> view = new LinkedHashMap<>();
                var roles = new ArrayList<Map<String, Object>>();
                view.put("nodeId", id); view.put("wave", row.get("wave")); view.put("nodeName", row.get("name"));
                view.put("coordinatorRoleId", null); view.put("roles", roles);
                return new ChatNodeRecord(view, roles);
            });
            boolean available = Boolean.TRUE.equals(row.get("available"));
            if (available && "coordinator".equals(row.get("role"))) node.view().put("coordinatorRoleId", row.get("role_key"));
            node.roles().add(Map.of("roleId", row.get("role_key"), "roleDisplayName", row.get("display_name"),
                    "availability", available ? "ready" : "unavailable"));
        }
        return nodes.values().stream().map(ChatNodeRecord::view).toList();
    }

    private List<Map<String, Object>> changes(Parameters args, boolean canConfirm) {
        return statements.changes(args).stream().map(row -> {
            Map<String, Object> change = new LinkedHashMap<>();
            change.put("id", row.get("id")); change.put("state", row.get("state"));
            change.put("basedOnRevision", row.get("based_on_revision"));
            change.put("basedOnSourceRequirementVersion", row.get("based_on_requirement_version"));
            change.put("nodeId", row.get("node_id")); change.put("wave", row.get("wave"));
            change.put("summary", row.get("proposed_title")); change.put("title", row.get("proposed_title"));
            change.put("description", row.get("proposed_description"));
            change.put("canConfirm", canConfirm && "pending".equals(row.get("state"))
                    && List.of("running", "waiting_reply", "needs_attention").contains(row.get("execution_state"))
                    && row.get("based_on_revision").equals(row.get("current_revision"))
                    && row.get("based_on_requirement_version").equals(row.get("source_version")));
            put(change, "effectiveRevision", row.get("effective_revision")); put(change, "confirmedBy", row.get("confirmed_by"));
            put(change, "confirmedAt", time(row.get("confirmed_at")));
            return change;
        }).toList();
    }

    private List<Map<String, Object>> failedRoles(Parameters args) {
        return statements.failedRoles(args).stream().map(row -> {
            Map<String, Object> role = new LinkedHashMap<>();
            role.put("taskId", row.get("id")); role.put("nodeId", row.get("node_id")); role.put("wave", row.get("wave"));
            role.put("roleDisplayName", row.get("display_name")); role.put("attemptNumber", row.get("current_attempt"));
            String reason = AgentRunStatus.message((String) row.get("reason_code"));
            put(role, "reason", reason);
            role.put("actions", "agent".equals(row.get("kind")) ? List.of("retry", "skip") : List.of("retry"));
            return role;
        }).toList();
    }

    private List<Map<String, Object>> requirements(Parameters args, boolean canConfirm) {
        return statements.requirements(args).stream().map(row -> {
            Map<String, Object> requirement = new LinkedHashMap<>();
            requirement.put("nodeId", row.get("node_id")); requirement.put("wave", row.get("wave"));
            requirement.put("title", row.get("title")); requirement.put("description", row.get("description"));
            requirement.put("revision", row.get("current_revision")); requirement.put("sourceVersion", row.get("source_version"));
            requirement.put("canConfirm", canConfirm);
            return requirement;
        }).toList();
    }

    private List<Map<String, Object>> reruns(Parameters args) {
        return statements.reruns(args).stream()
                .map(row -> Map.of("nodeId", row.get("node_id"), "wave", row.get("wave"), "nodeName", row.get("name"))).toList();
    }

    private static long decode(String lease, String cursor) {
        if (cursor.length() > 100) throw expired();
        int point = cursor.indexOf('.');
        if (point <= 0) throw expired();
        try {
            long value = Long.parseLong(cursor.substring(0, point));
            if (value < 1 || !Tokens.equal(encode(lease, value), cursor)) throw expired();
            return value;
        } catch (NumberFormatException e) { throw expired(); }
    }

    private static String encode(String lease, long value) {
        return value + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Tokens.hmac(lease.getBytes(StandardCharsets.UTF_8), "agentship-chat-page-v1\n" + value));
    }

    private static ApiException expired() { return new ApiException(410, "CURSOR_EXPIRED", "Pagination has expired, please try again."); }
    private static String time(Object stamp) { return stamp == null ? null : ((Timestamp) stamp).toInstant().toString(); }
    private static void put(Map<String, Object> value, String field, Object data) { if (data != null) value.put(field, data); }
}
