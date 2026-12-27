package agentship.platform.runtime.api;

import java.util.UUID;

/** Archive calls these operations inside its existing transaction. */
public interface ArchiveRunRepository {
    ArchiveRunRecord lockArchiveRun(UUID run);
    ArchiveRunRecord tryLockArchiveRun(UUID run, UUID requirement);
    boolean matchesFinalArtifact(UUID run, UUID artifact, String commit);
    void archiveChanged(UUID run);
}
