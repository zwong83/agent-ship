package agentship.platform.runtime.infrastructure.mapper;

import agentship.platform.runtime.model.record.NodeDependencyRecord;
import agentship.platform.runtime.model.record.NodeExecutionRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SchedulingMapper {
    List<Map<String, Object>> initializationCandidates(@Param("device") UUID device);

    int completeExecution(Map<String, ?> params);

    int completeRun(Map<String, ?> params);

    int ready(Map<String, ?> params);

    List<Map<String, Object>> roles(Map<String, ?> params);

    int nodeState(Map<String, ?> params);

    List<String> checkBlocker(Map<String, ?> params);

    int queueTask(Map<String, ?> params);

    int queueAttempt(Map<String, ?> params);

    int updateRun(Map<String, ?> params);

    List<NodeDependencyRecord> prerequisites(Map<String, ?> params);

    List<NodeExecutionRecord> nodes(Map<String, ?> params);
}
