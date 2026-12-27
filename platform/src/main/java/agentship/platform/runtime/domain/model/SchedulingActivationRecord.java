package agentship.platform.runtime.domain.model;

import java.util.List;

public record SchedulingActivationRecord(List<SchedulingNodeRecord> active, List<SchedulingNodeRecord> ready) {}
