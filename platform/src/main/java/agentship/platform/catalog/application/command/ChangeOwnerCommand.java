package agentship.platform.catalog.application.command;

import java.util.UUID;

public record ChangeOwnerCommand(String action, long version, String username, UUID userId) {}
