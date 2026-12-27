package agentship.platform.identity.model.record;

import java.util.UUID;

public record LoginCredentialRecord(UUID id, String displayName, String username, String passwordHash, boolean deactivated) {}
