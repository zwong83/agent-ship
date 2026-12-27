package agentship.platform.runtime.infrastructure.mapper;

import agentship.platform.runtime.model.record.WorkerTaskCandidateRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WorkerTaskMapper {
    List<Map<String, Object>> taskIds(@Param("task") UUID task, @Param("device") UUID device);

    Map<String, Object> lockAttempt(@Param("id") UUID id);

    int flagAttempt(Map<String, ?> params);

    int flagRun(@Param("id") UUID id, @Param("code") String code);

    List<WorkerTaskCandidateRecord> candidates(@Param("device") UUID device, @Param("agents") boolean agents);

    List<WorkerTaskCandidateRecord> renewal(@Param("id") UUID id, @Param("device") UUID device,
            @Param("agents") boolean agents);

    Long nextEpoch();

    int renew(Map<String, ?> params);

    int lease(Map<String, ?> params);

    int recordEvent(Map<String, ?> params);

    int saveGitProgress(Map<String, ?> params);

    int succeed(Map<String, ?> params);

    int eventAccepted(Map<String, ?> params);
}
