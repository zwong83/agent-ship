package agentship.platform.identity.model.dto;

import java.util.UUID;

public record UserDTO(UUID id, String displayName, String username) {}
