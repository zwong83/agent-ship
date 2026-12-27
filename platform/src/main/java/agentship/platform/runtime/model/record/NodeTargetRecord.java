package agentship.platform.runtime.model.record;

import java.util.UUID;

public record NodeTargetRecord(UUID run, UUID node, long wave) {}
