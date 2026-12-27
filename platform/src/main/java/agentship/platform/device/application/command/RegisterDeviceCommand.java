package agentship.platform.device.application.command;

import java.util.UUID;

public record RegisterDeviceCommand(UUID id, UUID actor, String name, String mode, String origin, byte[] digest,
        byte[] publicKey, String status) {}
