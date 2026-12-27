package agentship.platform.runtime.infrastructure.entity;

import java.util.UUID;

public record ChatMessageDO(UUID id, UUID run, UUID task, UUID event, String text, UUID reply) {}
