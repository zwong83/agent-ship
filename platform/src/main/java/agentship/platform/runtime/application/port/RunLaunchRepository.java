package agentship.platform.runtime.application.port;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface RunLaunchRepository {
    int reserve(Map<String, ?> params);

    Map<String, Object> receipt(Map<String, ?> params);

    int createRun(Map<String, ?> params);

    int createRevision(Map<String, ?> params);

    List<UUID> nodes(Map<String, ?> params);

    int createExecution(Map<String, ?> params);

    int createTask(Map<String, ?> params);

    int createAttempt(Map<String, ?> params);

    int finishReceipt(Map<String, ?> params);

    int audit(Map<String, ?> params);

    List<Map<String, Object>> lockRequirement(Map<String, ?> params);

    Boolean isDeputy(Map<String, ?> params);

    List<Map<String, Object>> lockWorkflow(Map<String, ?> params);

    Boolean canUseWorkflow(Map<String, ?> params);

    Long latestVersion(Map<String, ?> params);

    Integer publicationCount(Map<String, ?> params);

    List<UUID> agents(Map<String, ?> params);

    List<Map<String, Object>> lockAgent(Map<String, ?> params);

    Boolean canUseAgent(Map<String, ?> params);

    List<Map<String, Object>> repositoryIntent(Map<String, ?> params);

    Boolean otherLocalDevice(Map<String, ?> params);

    Boolean collectsRequirements(Map<String, ?> params);
}
