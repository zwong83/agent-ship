package agentship.platform.runtime.model.record;

import java.util.UUID;

public record RunRoleRecord(String roleKey, UUID agentId, long agentVersion, String role, int ordinal,
        String displayName) {}
