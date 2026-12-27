package agentship.platform.identity.model.record;

import java.util.UUID;

public record RegistrationStateRecord(UUID accountId, String status, boolean emailVerified, boolean phoneVerified,
        boolean emailRequired, boolean phoneRequired) {}
