package agentship.platform.catalog.domain.repository;

import agentship.platform.catalog.domain.model.ConfigKindEnum;
import agentship.platform.catalog.model.record.ConfigCursorPositionRecord;
import agentship.platform.catalog.model.record.ConfigDetailRecord;
import agentship.platform.catalog.model.record.ConfigHeaderRecord;
import agentship.platform.catalog.model.record.ConfigIdentityRecord;
import agentship.platform.catalog.model.record.ConfigReceiptRecord;
import agentship.platform.catalog.model.record.ProjectSummaryRecord;
import agentship.platform.shared.model.record.ActorRecord;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConfigRepository {
    boolean currentSession(ActorRecord actor);

    Optional<ConfigDetailRecord> get(ConfigKindEnum kind, UUID objectId, UUID actor);

    Optional<ConfigHeaderRecord> lock(ConfigKindEnum kind, UUID objectId, UUID actor);

    List<ConfigDetailRecord> list(ConfigKindEnum kind, UUID actor, UUID project, String needle,
                   ConfigCursorPositionRecord after, int count, boolean ownerOnly, boolean catalog, boolean usableFlow);

    boolean projectPermission(UUID project, UUID actor, String capability);

    List<ProjectSummaryRecord> projects(UUID actor, String needle, ConfigCursorPositionRecord after, int count);

    ConfigIdentityRecord owner(UUID id);

    List<ConfigIdentityRecord> deputies(UUID id);

    Optional<ConfigIdentityRecord> activeAccount(String username);

    void lockName(String key);

    Optional<ConfigHeaderRecord> requirementName(String key);

    void createBase(ConfigKindEnum kind, UUID id, UUID actor);

    void createRequirement(UUID id, UUID project, String name, String key, String description);

    void updateRequirement(UUID id, String name, String key, String description);

    void createFlow(UUID id, String name);

    void renameFlow(UUID id, String name);

    void createAgent(UUID id, String name, String roleKey);

    boolean roleKeyExists(String roleKey);

    void writeAgentVersion(UUID id, String name, String instruction, String skillRef, String workspaceAccess);

    void bumpVersion(UUID id);

    void addDeputy(UUID object, UUID target, UUID owner);

    boolean removeDeputy(UUID object, UUID target);

    void transfer(UUID object, UUID from, UUID to);

    ConfigReceiptRecord reserve(UUID actor, String scope, String key, byte[] digest);

    void finish(UUID actor, String scope, String key, String resultKind, UUID resultId);

    void audit(UUID actor, UUID object, ConfigKindEnum kind, String action, String requestId);
}
