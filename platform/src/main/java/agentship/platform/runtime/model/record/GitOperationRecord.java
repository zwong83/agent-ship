package agentship.platform.runtime.model.record;

import java.util.UUID;

public record GitOperationRecord(UUID id, String key, String effect, String target, String state,
        String providerResult) {}
