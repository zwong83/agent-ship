package agentship.platform.catalog.infrastructure.repository.impl;

import agentship.platform.catalog.domain.model.ConfigKindEnum;
import agentship.platform.catalog.domain.repository.ConfigRepository;
import agentship.platform.catalog.infrastructure.entity.ConfigAuditDO;
import agentship.platform.catalog.infrastructure.mapper.ConfigMapper;
import agentship.platform.catalog.model.record.ConfigCursorPositionRecord;
import agentship.platform.catalog.model.record.ConfigDetailRecord;
import agentship.platform.catalog.model.record.ConfigHeaderRecord;
import agentship.platform.catalog.model.record.ConfigIdentityRecord;
import agentship.platform.catalog.model.record.ConfigReceiptRecord;
import agentship.platform.catalog.model.record.ProjectSummaryRecord;
import agentship.platform.persistence.Parameters;
import agentship.platform.shared.model.record.ActorRecord;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class ConfigRepositoryImpl implements ConfigRepository {
    private final ConfigMapper statements;

    ConfigRepositoryImpl(ConfigMapper statements) {
        this.statements = statements;
    }

    @Override
    public boolean currentSession(ActorRecord actor) {
        return Boolean.TRUE.equals(statements.currentSession(args(actor.id()).with("session",actor.sessionId())));
    }

    @Override
    public Optional<ConfigDetailRecord> get(ConfigKindEnum kind, UUID objectId, UUID actor) {
        return statements.get(objectArgs(kind, objectId, actor));
    }

    @Override
    public Optional<ConfigHeaderRecord> lock(ConfigKindEnum kind, UUID objectId, UUID actor) {
        return statements.lock(objectArgs(kind, objectId, actor));
    }

    @Override
    public List<ConfigDetailRecord> list(ConfigKindEnum kind, UUID actor, UUID project, String needle,
                   ConfigCursorPositionRecord after, int count, boolean ownerOnly, boolean catalog, boolean usableFlow) {
        var params = args(actor).with("kind", kind.database).with("needle", needle)
                .with("count", count).with("project", project).with("catalog", catalog)
                .with("ownerOnly", ownerOnly).with("usableFlow", usableFlow);
        if (after != null) params.with("afterName", after.name()).with("afterId", after.id());
        return statements.list(params);
    }

    @Override
    public boolean projectPermission(UUID project, UUID actor, String capability) {
        return Boolean.TRUE.equals(statements.projectPermission(args(actor).with("project",project).with("capability",capability)));
    }

    @Override
    public List<ProjectSummaryRecord> projects(UUID actor, String needle, ConfigCursorPositionRecord after, int count) {
        Parameters params = args(actor).with("needle",needle).with("count",count);
        if (after != null) {
            params.with("afterName",after.name()).with("afterId",after.id());
        }
        return statements.projects(params);
    }

    @Override
    public ConfigIdentityRecord owner(UUID id) {
        return statements.owner(id);
    }

    @Override
    public List<ConfigIdentityRecord> deputies(UUID id) {
        return statements.deputies(id);
    }

    @Override
    public Optional<ConfigIdentityRecord> activeAccount(String username) {
        return statements.activeAccount(username);
    }

    @Override
    public void lockName(String key) {
        statements.lockName(key);
    }

    @Override
    public Optional<ConfigHeaderRecord> requirementName(String key) {
        return statements.requirementName(key);
    }

    @Override
    public void createBase(ConfigKindEnum kind, UUID id, UUID actor) {
        statements.createBase(objectArgs(kind,id,actor));
    }

    @Override
    public void createRequirement(UUID id, UUID project, String name, String key, String description) {
        statements.createRequirement(id, project, name, key, description);
    }

    @Override
    public void updateRequirement(UUID id, String name, String key, String description) {
        statements.updateRequirement(id, name, key, description);
    }

    @Override
    public void createFlow(UUID id, String name) {
        statements.createFlow(id, name);
    }

    @Override
    public void renameFlow(UUID id, String name) {
        statements.renameFlow(id, name);
    }

    @Override
    public void createAgent(UUID id, String name, String roleKey) {
        statements.createAgent(id, name);
        statements.createDefinition(id, roleKey);
    }

    @Override
    public boolean roleKeyExists(String roleKey) {
        return Boolean.TRUE.equals(statements.roleKeyExists(roleKey));
    }

    @Override
    public void writeAgentVersion(UUID id, String name, String instruction, String skillRef, String workspaceAccess) {
        statements.renameAgent(id, name);
        statements.writeAgentVersion(id, name, instruction, skillRef, workspaceAccess);
    }

    @Override
    public void bumpVersion(UUID id) {
        statements.bumpVersion(id);
    }

    @Override
    public void addDeputy(UUID object, UUID target, UUID owner) {
        statements.addDeputy(object, target, owner);
        bumpVersion(object);
    }

    @Override
    public boolean removeDeputy(UUID object, UUID target) {
        int removed = statements.removeDeputy(object, target);
        if (removed == 0) {
            return false;
        }
        bumpVersion(object);
        return true;
    }

    @Override
    public void transfer(UUID object, UUID from, UUID to) {
        statements.transfer(object, to);
        statements.revokeDeputies(object, from, to);
    }

    @Override
    public ConfigReceiptRecord reserve(UUID actor, String scope, String key, byte[] digest) {
        Parameters params = args(actor).with("scope",scope).with("key",key)
                .with("digest",digest);
        int inserted = statements.reserve(params);
        if (inserted == 1) {
            return new ConfigReceiptRecord(digest,null,null,true);
        }
        return statements.receipt(params);
    }

    @Override
    public void finish(UUID actor, String scope, String key, String resultKind, UUID resultId) {
        statements.finish(actor, scope, key, resultKind, resultId);
    }

    @Override
    public void audit(UUID actor, UUID object, ConfigKindEnum kind, String action, String requestId) {
        statements.audit(new ConfigAuditDO(UUID.randomUUID(), requestId, actor, kind.database, object, action));
    }

    private static Parameters args(UUID actor) {
        return new Parameters("actor",actor);
    }

    private static Parameters objectArgs(ConfigKindEnum kind, UUID id, UUID actor) {
        return args(actor).with("kind",kind.database).with("id",id);
    }
}
