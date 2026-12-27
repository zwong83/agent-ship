package agentship.platform.runtime.api;

import java.util.Map;
import java.util.UUID;

public record RunDetailsRecord(Map<String, Object> body, Map<UUID, Map<String, Object>> artifacts) {}
