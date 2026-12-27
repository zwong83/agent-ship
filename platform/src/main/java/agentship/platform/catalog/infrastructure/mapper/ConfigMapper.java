package agentship.platform.catalog.infrastructure.mapper;

import agentship.platform.catalog.infrastructure.entity.ConfigAuditDO;
import agentship.platform.catalog.model.record.ConfigDetailRecord;
import agentship.platform.catalog.model.record.ConfigHeaderRecord;
import agentship.platform.catalog.model.record.ConfigIdentityRecord;
import agentship.platform.catalog.model.record.ConfigReceiptRecord;
import agentship.platform.catalog.model.record.ProjectSummaryRecord;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ConfigMapper {
    Boolean currentSession(Map<String, ?> params);

    Optional<ConfigDetailRecord> get(Map<String, ?> params);

    Optional<ConfigHeaderRecord> lock(Map<String, ?> params);

    List<ConfigDetailRecord> list(Map<String, ?> params);

    Boolean projectPermission(Map<String, ?> params);

    List<ProjectSummaryRecord> projects(Map<String, ?> params);

    ConfigIdentityRecord owner(@Param("id") UUID id);

    List<ConfigIdentityRecord> deputies(@Param("id") UUID id);

    Optional<ConfigIdentityRecord> activeAccount(@Param("username") String username);

    void lockName(@Param("key") String key);

    Optional<ConfigHeaderRecord> requirementName(@Param("key") String key);

    int createBase(Map<String, ?> params);

    int createRequirement(@Param("id") UUID id, @Param("project") UUID project, @Param("name") String name,
            @Param("nameKey") String nameKey, @Param("description") String description);

    int updateRequirement(@Param("id") UUID id, @Param("name") String name, @Param("nameKey") String nameKey,
            @Param("description") String description);

    int createFlow(@Param("id") UUID id, @Param("name") String name);

    int renameFlow(@Param("id") UUID id, @Param("name") String name);

    int createAgent(@Param("id") UUID id, @Param("name") String name);

    int createDefinition(@Param("id") UUID id, @Param("roleKey") String roleKey);

    Boolean roleKeyExists(@Param("roleKey") String roleKey);

    int renameAgent(@Param("id") UUID id, @Param("name") String name);

    int writeAgentVersion(@Param("id") UUID id, @Param("name") String name,
            @Param("instruction") String instruction, @Param("skillRef") String skillRef,
            @Param("workspaceAccess") String workspaceAccess);

    int bumpVersion(@Param("id") UUID id);

    int addDeputy(@Param("object") UUID object, @Param("target") UUID target, @Param("owner") UUID owner);

    int removeDeputy(@Param("object") UUID object, @Param("target") UUID target);

    int transfer(@Param("object") UUID object, @Param("to") UUID to);

    int revokeDeputies(@Param("object") UUID object, @Param("from") UUID from, @Param("to") UUID to);

    int reserve(Map<String, ?> params);

    ConfigReceiptRecord receipt(Map<String, ?> params);

    int finish(@Param("actor") UUID actor, @Param("scope") String scope, @Param("key") String key,
            @Param("kind") String kind, @Param("result") UUID result);

    int audit(ConfigAuditDO input);
}
