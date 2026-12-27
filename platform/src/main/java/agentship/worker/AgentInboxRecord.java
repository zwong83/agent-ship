package agentship.worker;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import java.util.UUID;

record AgentInboxRecord(String id, String task, String session, String kind, String text, long revision) {
    private static final Set<String> KINDS = Set.of("message", "handoff", "answer", "continue_without_answer", "change_confirmed");
    static AgentInboxRecord parse(JsonNode value) {
        String id = value.path("id").asText(), task = value.path("taskId").asText(), session = value.path("sessionRef").asText();
        String kind = value.path("kind").asText(), text = value.path("text").asText();
        if (!uuid(id) || !uuid(task) || session.isBlank() || session.length() > 500 || !KINDS.contains(kind)
                || text.length() > 10_000 || text.indexOf(0) >= 0) return null;
        return new AgentInboxRecord(id, task, session, kind, text, value.path("requirementRevision").asLong());
    }

    private static boolean uuid(String value) {
        try { return UUID.fromString(value).toString().equals(value); }
        catch (IllegalArgumentException malformed) { return false; }
    }

    boolean answer() { return kind.equals("answer") || kind.equals("continue_without_answer"); }

    String prompt() {
        return switch (kind) {
            case "answer" -> "Operator answer to your prior question:\n" + text;
            case "continue_without_answer" -> "The question was canceled. Please continue based on the information available.";
            case "change_confirmed" -> "A later requirement revision was confirmed. Continue this task with its original pinned input.";
            default -> "Operator message for your current role:\n" + text;
        };
    }
}
