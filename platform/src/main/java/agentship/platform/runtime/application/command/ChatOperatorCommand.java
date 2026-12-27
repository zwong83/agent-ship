package agentship.platform.runtime.application.command;

import java.util.UUID;

public record ChatOperatorCommand(UUID run, UUID actor, String scope, String key, byte[] digest) {}
