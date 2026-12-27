package agentship.platform.runtime.model.record;

import java.util.UUID;

public record WorkerTaskCandidateRecord(UUID id, UUID requirement, UUID run, String kind, int stage, int node,
        int role) {
    public boolean isGit() { return "git".equals(kind); }
}
