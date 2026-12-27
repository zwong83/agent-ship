package agentship.platform.runtime.model.record;

import java.util.Map;
import java.util.UUID;

public record TaskContextRecord(UUID task, Map<String, Object> run, Map<String, Object> attempt) {
    public UUID runId() { return (UUID) run.get("id"); }
    public UUID deviceId() { return (UUID) run.get("device_id"); }
    public long epoch() { return ((Number) attempt.get("lease_epoch")).longValue(); }
    public boolean isGit() { return "git".equals(attempt.get("kind")); }
}
