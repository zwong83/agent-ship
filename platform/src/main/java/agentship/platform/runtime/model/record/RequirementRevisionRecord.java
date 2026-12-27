package agentship.platform.runtime.model.record;

import java.util.UUID;

public record RequirementRevisionRecord(NodeTargetRecord node, UUID actor, UUID requirement, long revision,
        long sourceVersion, UUID execution) {
    public long next() { return revision + 1; }
}
