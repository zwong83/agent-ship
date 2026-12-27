package agentship.platform.identity.application.command;

import java.util.UUID;

public record CreateAccountCommand(UUID accountId, String name, String username, String usernameKey, String email,
        String emailKey, String phone, String passwordHash, String status, boolean requireContactVerification) {}
