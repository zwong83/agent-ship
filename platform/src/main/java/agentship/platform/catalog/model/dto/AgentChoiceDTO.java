package agentship.platform.catalog.model.dto;

import java.util.UUID;

public record AgentChoiceDTO(UUID id, String name, String availability, String description) {}
