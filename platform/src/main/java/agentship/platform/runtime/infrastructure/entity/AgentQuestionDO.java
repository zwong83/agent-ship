package agentship.platform.runtime.infrastructure.entity;

import java.util.UUID;

public record AgentQuestionDO(UUID id, UUID run, UUID task, UUID attempt, UUID event, String session, String text) {}
