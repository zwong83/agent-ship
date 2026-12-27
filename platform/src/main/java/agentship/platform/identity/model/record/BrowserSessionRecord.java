package agentship.platform.identity.model.record;

import java.util.UUID;

public record BrowserSessionRecord(UUID accountId, UUID sessionId, String displayName, String username) {}
