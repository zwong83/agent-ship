package agentship.platform.runtime.model.record;

import java.util.List;
import java.util.Map;

public record ChatNodeRecord(Map<String, Object> view, List<Map<String, Object>> roles) {}
