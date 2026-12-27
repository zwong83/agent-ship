package agentship.platform.runtime.infrastructure.mapper;

import agentship.platform.runtime.infrastructure.entity.GitCompletionDO;
import agentship.platform.runtime.model.record.GitObservationRecord;
import agentship.platform.runtime.model.record.GitOperationRecord;
import agentship.platform.runtime.model.record.GitRepositoryRecord;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface GitPreparationMapper {
    int createOperation(Map<String, ?> params);

    GitOperationRecord lockOperation(Map<String, ?> params);

    UUID operationId(@Param("key") String key);

    List<Instant> grantDeadline(@Param("run") UUID run, @Param("effect") String effect,
            @Param("target") String target, @Param("owner") UUID owner);

    int associateTask(@Param("operation") UUID operation, @Param("task") UUID task);

    int dispatch(@Param("task") UUID task, @Param("epoch") long epoch, @Param("deadline") Timestamp deadline,
            @Param("id") UUID id);

    Boolean scopedToTask(@Param("id") UUID id, @Param("task") UUID task);

    List<UUID> successfulRepositories(@Param("id") UUID id);

    GitObservationRecord confirmedObservation(@Param("id") UUID id);

    int insertEvidence(Map<String, ?> params);

    int observe(Map<String, ?> params);

    int markUnknown(@Param("id") UUID id);

    int insertRepository(Map<String, ?> params);

    GitRepositoryRecord findRepository(Map<String, ?> params);

    GitRepositoryRecord repository(@Param("id") UUID id);

    int defaultBranch(@Param("id") UUID id, @Param("branch") String branch);

    int completeRun(GitCompletionDO input);

    int markPreparing(@Param("run") UUID run);

    Map<String, Object> revision(Map<String, ?> params);
}
