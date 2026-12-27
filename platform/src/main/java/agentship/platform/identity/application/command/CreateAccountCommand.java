package agentship.platform.identity.application.command;

import java.util.UUID;

public record CreateAccountCommand(UUID accountId, String name, String username, String email, String passwordHash) {}
