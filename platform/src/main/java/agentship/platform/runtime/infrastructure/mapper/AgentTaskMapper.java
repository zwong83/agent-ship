package agentship.platform.runtime.infrastructure.mapper;

import agentship.platform.runtime.model.record.AgentArtifactRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AgentTaskMapper {
    Boolean claimable(Map<String, ?> params);

    int startExecution(Map<String, ?> params);

    int pinRevision(Map<String, ?> params);

    Map<String, Object> dispatchDetails(@Param("task") UUID task);

    List<UUID> dependencies(Map<String, ?> params);

    List<AgentArtifactRecord> upstream(Map<String, ?> params);

    List<AgentArtifactRecord> siblings(Map<String, ?> params);

    int pinCheckCycle(Map<String, ?> params);

    int pinCheckWave(Map<String, ?> params);

    List<Map<String, Object>> checkCandidate(Map<String, ?> params);

    int progress(Map<String, ?> params);

    int saveArtifact(Map<String, ?> params);

    int recordCheckCycle(Map<String, ?> params);

    int recordCheckWave(Map<String, ?> params);

    int skipRepairBranch(Map<String, ?> params);

    Boolean hasDescription(Map<String, ?> params);

    int fail(Map<String, ?> params);

    int awaitReply(Map<String, ?> params);

    int nodeState(Map<String, ?> params);
}
