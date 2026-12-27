package agentship.worker;

import java.nio.file.Path;

record WorkspaceArtifactRecord(Path repository, String commit, String path, byte[] content) {}
