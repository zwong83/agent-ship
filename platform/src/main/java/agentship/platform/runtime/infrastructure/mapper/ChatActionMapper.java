package agentship.platform.runtime.infrastructure.mapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChatActionMapper {
    List<Map<String, Object>> send(Map<String, ?> params);

    List<Map<String, Object>> resolve(Map<String, ?> params);

    List<Map<String, Object>> failedRole(@Param("run") UUID run, @Param("task") UUID task);

    int cancelInbox(Map<String, ?> params);

    int retryRole(Map<String, ?> params);

    int insertAttempt(Map<String, ?> params);

    int skipRole(Map<String, ?> params);

    int resumeExecution(@Param("execution") UUID execution);

    List<Map<String, Object>> activeRequirement(Map<String, ?> params);

    List<Map<String, Object>> proposal(Map<String, ?> params);

    int addProposal(Map<String, ?> params);

    int confirmProposal(Map<String, ?> params);

    int recordRevision(Map<String, ?> params);

    int updateRun(Map<String, ?> params);

    int completeExecution(Map<String, ?> params);

    int rejectStaleProposals(Map<String, ?> params);

    List<Map<String, Object>> canRerun(Map<String, ?> params);

    int blockDescendants(Map<String, ?> params);

    int rerun(Map<String, ?> params);
}
