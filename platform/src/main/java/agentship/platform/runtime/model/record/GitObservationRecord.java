package agentship.platform.runtime.model.record;

import java.util.UUID;

public record GitObservationRecord(String outcome, UUID repository, String branch, String commit) {}
