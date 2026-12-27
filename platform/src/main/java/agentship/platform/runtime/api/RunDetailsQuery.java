package agentship.platform.runtime.api;

import agentship.platform.shared.model.record.ActorRecord;
import java.util.UUID;

public interface RunDetailsQuery {
    /** Artifact projections reference the same fields that are included in the response body. */

    RunDetailsRecord detail(ActorRecord actor, UUID run);
}
