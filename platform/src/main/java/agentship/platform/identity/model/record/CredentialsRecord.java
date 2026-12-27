package agentship.platform.identity.model.record;

import agentship.platform.identity.model.dto.UserDTO;

public record CredentialsRecord(UserDTO user, String hash) {}
