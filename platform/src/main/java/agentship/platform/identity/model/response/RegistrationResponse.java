package agentship.platform.identity.model.response;

import java.time.OffsetDateTime;
import java.util.List;

public record RegistrationResponse(String status, List<String> requiredChannels, String registrationRef,
        OffsetDateTime expiresAt) {}
