package agentship.platform.identity.model.request;

import java.util.UUID;

public record LoginRequest(String identifier, String password, UUID replace) {}
