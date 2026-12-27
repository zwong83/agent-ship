package agentship.worker;

import java.util.Map;

record GitRepositoryRecord(String provider, String repositoryId, String displayName, String defaultBranch) {
    Map<String,Object> view() { return Map.of("provider",provider,"repositoryId",repositoryId,"displayName",displayName,"defaultBranch",defaultBranch); }
}
