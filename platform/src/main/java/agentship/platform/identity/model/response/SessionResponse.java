package agentship.platform.identity.model.response;

import agentship.platform.identity.model.dto.UserDTO;

public record SessionResponse(UserDTO user, String csrfToken) {}
