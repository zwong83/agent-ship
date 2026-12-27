package agentship.platform.catalog.infrastructure.mapper;

import agentship.platform.catalog.infrastructure.entity.WorkflowCheckDO;
import agentship.platform.catalog.infrastructure.entity.WorkflowDependencyDO;
import agentship.platform.catalog.infrastructure.entity.WorkflowNodeDO;
import agentship.platform.catalog.infrastructure.entity.WorkflowRouteDO;
import agentship.platform.catalog.infrastructure.entity.WorkflowStageDO;
import agentship.platform.catalog.model.record.WorkflowRoleRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WorkflowMapper {
    Long nextVersion(@Param("id") UUID id);

    int insertVersion(Map<String, ?> params);

    int insertStage(Map<String, ?> params);

    int insertNode(Map<String, ?> params);

    int insertDependency(Map<String, ?> params);

    int insertCheck(Map<String, ?> params);

    int insertRoute(Map<String, ?> params);

    int seal(Map<String, ?> params);

    List<UUID> lockAgent(Map<String, ?> params);

    List<Long> visibleVersion(Map<String, ?> params);

    Boolean currentSession(@Param("actor") UUID actor, @Param("session") UUID session);

    String workspaceAccess(Map<String, ?> params);

    List<String> previousAccess(Map<String, ?> params);

    int insertRole(Map<String, ?> params);

    List<WorkflowDependencyDO> dependencies(Map<String, ?> params);

    List<WorkflowRoleRecord> roles(Map<String, ?> params);

    List<WorkflowCheckDO> checks(Map<String, ?> params);

    List<WorkflowRouteDO> routes(Map<String, ?> params);

    List<WorkflowNodeDO> nodes(Map<String, ?> params);

    List<WorkflowStageDO> stages(Map<String, ?> params);
}
