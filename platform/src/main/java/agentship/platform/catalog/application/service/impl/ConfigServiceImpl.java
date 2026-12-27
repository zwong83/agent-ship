package agentship.platform.catalog.application.service.impl;

import agentship.platform.catalog.application.command.ChangeOwnerCommand;
import agentship.platform.catalog.application.command.ConfigDraftCommand;
import agentship.platform.catalog.application.converter.WorkflowGraphConverter;
import agentship.platform.catalog.application.query.ConfigCursor;
import agentship.platform.catalog.application.service.ConfigService;
import agentship.platform.catalog.domain.model.ConfigKindEnum;
import agentship.platform.catalog.domain.repository.ConfigRepository;
import agentship.platform.catalog.domain.repository.WorkflowRepository;
import agentship.platform.catalog.model.dto.AgentChoiceDTO;
import agentship.platform.catalog.model.record.ConfigCursorPositionRecord;
import agentship.platform.catalog.model.record.ConfigDetailRecord;
import agentship.platform.catalog.model.record.ConfigHeaderRecord;
import agentship.platform.catalog.model.record.ConfigIdentityRecord;
import agentship.platform.catalog.model.record.ConfigReceiptRecord;
import agentship.platform.catalog.model.record.ProjectSummaryRecord;
import agentship.platform.catalog.model.response.ConfigPageResponse;
import agentship.platform.catalog.model.response.OwnershipReceiptResponse;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.exception.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConfigServiceImpl implements ConfigService {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_.-]{1,100}");
    private static final Set<String> PURPOSES = Set.of("view","edit","start","use");

    private final ConfigRepository store;
    private final ConfigCursor cursor;
    private final ObjectMapper mapper;
    private final WorkflowRepository workflows;

    ConfigServiceImpl(ConfigRepository store, ConfigCursor cursor, ObjectMapper mapper, WorkflowRepository workflows) {
        this.store = store;
        this.cursor = cursor;
        this.mapper = mapper;
        this.workflows = workflows;
    }

    @Override
    @Transactional(readOnly = true)
    public ConfigPageResponse<Map<String,Object>> listProjects(ActorRecord actor, String query, String token, Integer pageSize) {
        String needle = search(query);
        String scope = scope(actor.id(),"projects",needle);
        int size = boundedSize(pageSize,false);
        List<ProjectSummaryRecord> projects = store.projects(actor.id(),needle,cursor.decode(token,scope),size+1);
        return page(projects,size,scope,
                project -> Map.of("id",project.id(),"name",project.name()),
                project -> new ConfigCursorPositionRecord(project.sortName(),project.id()));
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConfigPageResponse<Map<String,Object>> list(ActorRecord actor, ConfigKindEnum kind, UUID project, String query, String purpose,
                                         UUID requirement, String token, Integer pageSize) {
        if (!PURPOSES.contains(purpose) || ("start".equals(purpose) && kind != ConfigKindEnum.REQUIREMENT)
                || ("use".equals(purpose) && kind != ConfigKindEnum.FLOW)
                || (requirement != null && !"use".equals(purpose)) || (project != null && kind != ConfigKindEnum.REQUIREMENT)) {
            throw invalid("Configuration type does not match query purpose");
        }
        if ("use".equals(purpose)) {
            if (requirement == null) {
                throw invalid("Please select the requirements that need to be activated");
            }
            ConfigDetailRecord context = visible(ConfigKindEnum.REQUIREMENT,requirement,actor.id(),false);
            if (!context.owner().equals(actor.id())) {
                throw forbidden();
            }
        }
        if (project != null && !store.projectPermission(project,actor.id(),"view_project")) {
            throw notFound();
        }
        String needle = search(query);
        String scope = scope(actor.id(),kind.wire,purpose,project,requirement,needle);
        int size = boundedSize(pageSize,false);
        List<ConfigDetailRecord> rows = store.list(kind,actor.id(),project,needle,cursor.decode(token,scope),
                size+1,"start".equals(purpose),false,"use".equals(purpose));
        return page(rows,size,scope,row -> summary(kind,row,actor.id()),
                row -> new ConfigCursorPositionRecord(row.sortName(),row.id()));
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConfigPageResponse<AgentChoiceDTO> catalog(ActorRecord actor, UUID flow, String query, String token, Integer pageSize) {
        if (flow != null) {
            visible(ConfigKindEnum.FLOW,flow,actor.id(),false);
        }
        String needle = search(query);
        String scope = scope(actor.id(),"agent-catalog",flow,needle);
        int size = boundedSize(pageSize,true);
        List<ConfigDetailRecord> rows = store.list(ConfigKindEnum.AGENT,actor.id(),null,needle,cursor.decode(token,scope),
                size+1,false,true,false);
        return page(rows,size,scope,
                row -> new AgentChoiceDTO(row.agentId(),row.agentName(),"unknown",row.instruction()),
                row -> new ConfigCursorPositionRecord(row.agentSortName(),row.agentId()));
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String,Object> detail(ActorRecord actor, ConfigKindEnum kind, UUID id) {
        ConfigDetailRecord row = visible(kind,id,actor.id(),false);
        return projectDetail(kind,row,actor.id());
    }

    @Override
    @Transactional
    public Map<String,Object> create(ActorRecord actor, ConfigKindEnum kind, String requestKey, JsonNode body, String requestId) {
        requireCurrentSession(actor);
        ConfigDraftCommand draft = draft(kind,body,false);
        String scope = "configuration:create:" + kind.wire;
        ConfigReceiptRecord receipt = reserve(actor,scope,requestKey,draft);
        if (!receipt.fresh()) {
            lock(kind,receipt.resultId(),actor);
            return detail(actor,kind,receipt.resultId());
        }
        UUID id = UUID.randomUUID();
        switch (kind) {
            case REQUIREMENT -> {
                if (!store.projectPermission(draft.project(),actor.id(),"create_requirement")) {
                    throw forbidden();
                }
                String key = nameKey(draft.name());
                requireUniqueRequirement(key,null,actor.id());
                store.createBase(kind,id,actor.id());
                store.createRequirement(id,draft.project(),draft.name(),key,draft.description());
            }
            case FLOW -> {
                store.createBase(kind,id,actor.id());
                store.createFlow(id,draft.name());
                workflows.save(id,draft.workflow(),actor);
            }
            case AGENT -> {
                store.lockName("agent:" + draft.roleKey());
                if (store.roleKeyExists(draft.roleKey())) {
                    throw new ApiException(409,"NAME_UNAVAILABLE","The role ID is not available");
                }
                store.createBase(kind,id,actor.id());
                store.createAgent(id,draft.name(),draft.roleKey());
                store.writeAgentVersion(id,draft.name(),draft.description(),draft.skillRef(),draft.workspaceAccess() == null ? "legacy" : draft.workspaceAccess());
            }
        }
        store.finish(actor.id(),scope,requestKey,"configuration",id);
        store.audit(actor.id(),id,kind,"create",requestId);
        return detail(actor,kind,id);
    }

    @Override
    @Transactional
    public Map<String,Object> update(ActorRecord actor, ConfigKindEnum kind, UUID id, String requestKey, JsonNode body, String requestId) {
        ConfigDraftCommand draft = draft(kind,body,true);
        ConfigHeaderRecord header = lock(kind,id,actor);
        ConfigDetailRecord current = visible(kind,id,actor.id(),true);
        String scope = "configuration:update:" + kind.wire + ":" + id;
        if (!reserve(actor,scope,requestKey,draft).fresh()) {
            return projectDetail(kind,current,actor.id());
        }
        requireVersion(header,draft.version());
        switch (kind) {
            case REQUIREMENT -> {
                if (!draft.project().equals(current.project())) {
                    throw invalid("Items that are already in demand cannot be changed");
                }
                String key = nameKey(draft.name());
                requireUniqueRequirement(key,id,actor.id());
                store.updateRequirement(id,draft.name(),key,draft.description());
            }
            case FLOW -> {
                store.renameFlow(id,draft.name());
                workflows.save(id,draft.workflow(),actor);
            }
            case AGENT -> {
                if (!draft.roleKey().equals(current.roleKey())) {
                    throw invalid("The role ID of an existing Agent cannot be changed.");
                }
                store.writeAgentVersion(current.agentId(),draft.name(),draft.description(),draft.skillRef(),draft.workspaceAccess() == null ? current.workspaceAccess() : draft.workspaceAccess());
            }
        }
        store.bumpVersion(id);
        store.finish(actor.id(),scope,requestKey,"configuration",id);
        store.audit(actor.id(),id,kind,"update",requestId);
        return detail(actor,kind,id);
    }

    @Override
    @Transactional
    public OwnershipReceiptResponse changeOwner(ActorRecord actor, ConfigKindEnum kind, UUID id, String requestKey, JsonNode body, String requestId) {
        ChangeOwnerCommand command = ownershipCommand(body);
        ConfigHeaderRecord header = lock(kind,id,actor);
        String scope = "configuration:ownership:" + kind.wire + ":" + id;
        boolean currentOwner = header.owner().equals(actor.id());
        if (!currentOwner && !"transfer".equals(command.action())) {
            denyOwnership(kind,id,actor.id());
        }
        ConfigReceiptRecord prior = reserve(actor,scope,requestKey,command);
        if (!prior.fresh()) {
            if (!currentOwner && !"transfer".equals(prior.resultKind())) {
                denyOwnership(kind,id,actor.id());
            }
            return new OwnershipReceiptResponse(true,true,prior.resultId());
        }
        if (!currentOwner) {
            denyOwnership(kind,id,actor.id());
        }
        requireVersion(header,command.version());
        if ("remove_deputy".equals(command.action())) {
            if (!store.removeDeputy(id,command.userId())) {
                throw memberUnavailable();
            }
        } else {
            UUID target = store.activeAccount(command.username()).map(ConfigIdentityRecord::id)
                    .filter(value -> !value.equals(actor.id())).orElseThrow(ConfigServiceImpl::memberUnavailable);
            if ("transfer".equals(command.action())) {
                store.transfer(id,actor.id(),target);
            } else {
                store.addDeputy(id,target,actor.id());
            }
        }
        UUID receiptId = UUID.randomUUID();
        store.finish(actor.id(),scope,requestKey,command.action(),receiptId);
        store.audit(actor.id(),id,kind,command.action(),requestId);
        return new OwnershipReceiptResponse(true,false,receiptId);
    }

    private <T,R> ConfigPageResponse<R> page(List<T> rows, int size, String scope, Function<T,R> projection,
                               Function<T,ConfigCursorPositionRecord> position) {
        List<T> shown = rows.size() > size ? rows.subList(0,size) : rows;
        String next = rows.size() > size ? cursor.encode(scope,position.apply(shown.getLast())) : null;
        return new ConfigPageResponse<>(shown.stream().map(projection).toList(),next);
    }

    private ConfigHeaderRecord lock(ConfigKindEnum kind, UUID id, ActorRecord actor) {
        ConfigHeaderRecord header = store.lock(kind,id,actor.id()).orElseThrow(ConfigServiceImpl::notFound);
        requireCurrentSession(actor);
        return header;
    }

    private void requireCurrentSession(ActorRecord actor) {
        if (!store.currentSession(actor)) {
            throw new ApiException(401,"UNAUTHENTICATED","Please log in again");
        }
    }

    private ConfigDetailRecord visible(ConfigKindEnum kind, UUID id, UUID actor, boolean edit) {
        ConfigDetailRecord row = store.get(kind,id,actor).orElseThrow(ConfigServiceImpl::notFound);
        if (row.owner().equals(actor) || row.deputy()) {
            return row;
        }
        if (edit && row.formerDeputy()) {
            throw new ApiException(403,"ACCESS_REVOKED","You have been removed and cannot continue to edit this configuration");
        }
        throw notFound();
    }

    private void denyOwnership(ConfigKindEnum kind, UUID id, UUID actor) {
        visible(kind,id,actor,false);
        throw forbidden();
    }

    private void requireUniqueRequirement(String key, UUID except, UUID actor) {
        store.lockName("requirement:" + key);
        store.requirementName(key).filter(row -> !row.id().equals(except)).ifPresent(row -> {
            if (row.owner().equals(actor)) {
                throw new ApiException(409,"REQUIREMENT_EXISTS","Please select an existing requirement with the same name",
                        Map.of("existingRequirementId",row.id()));
            }
            throw new ApiException(409,"NAME_UNAVAILABLE","The name is not available, please change it.");
        });
    }

    private ConfigReceiptRecord reserve(ActorRecord actor, String scope, String key, Object payload) {
        if (key == null || key.isBlank() || key.length() > 200 || key.indexOf(0) >= 0) {
            throw invalid("Invalid request id");
        }
        byte[] digest = digest(payload);
        ConfigReceiptRecord receipt = store.reserve(actor.id(),scope,key,digest);
        if (!MessageDigest.isEqual(digest,receipt.digest()) || (!receipt.fresh() && receipt.resultId() == null)) {
            throw new ApiException(409,"IDEMPOTENCY_CONFLICT","This request ID has been used in a different request");
        }
        return receipt;
    }

    private byte[] digest(Object payload) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(payload));
        } catch (NoSuchAlgorithmException | JsonProcessingException failure) {
            throw new IllegalStateException("Cannot fingerprint configuration command",failure);
        }
    }

    private Map<String,Object> projectDetail(ConfigKindEnum kind, ConfigDetailRecord row, UUID actor) {
        Map<String,Object> result = summary(kind,row,actor);
        result.put("owner",store.owner(row.owner()));
        result.put("deputies",store.deputies(row.id()));
        Map<String,Object> data = new LinkedHashMap<>();
        switch (kind) {
            case REQUIREMENT -> {
                data.put("projectId",row.project());
                data.put("description",row.description());
            }
            case FLOW -> data.put("stages",workflows.read(row.id(),row.workflowVersion()).stages());
            case AGENT -> {
                data.put("roleKey",row.roleKey());
                data.put("workspaceAccess",row.workspaceAccess());
                data.put("description",row.instruction());
                if (row.skillRef() != null) {
                    data.put("skillRef",row.skillRef());
                }
            }
        }
        result.put("data",data);
        return result;
    }

    private Map<String,Object> summary(ConfigKindEnum kind, ConfigDetailRecord row, UUID actor) {
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("id",row.id());
        result.put("kind",kind.wire);
        result.put("name",row.name());
        result.put("version",row.version());
        if (kind == ConfigKindEnum.FLOW) {
            result.put("workflowVersion",row.workflowVersion());
        }
        if (kind == ConfigKindEnum.REQUIREMENT) {
            result.put("projectId",row.project());
            result.put("repository",row.repositoryId() == null ? null : Map.of(
                    "provider",row.provider(),"repositoryId",row.repositoryId(),"displayName",row.repositoryName()));
        }
        List<String> actions = new ArrayList<>(List.of("view","edit"));
        if (row.owner().equals(actor)) {
            actions.add("manage_members");
            if (kind == ConfigKindEnum.REQUIREMENT) {
                actions.add("start");
            }
        }
        if (kind == ConfigKindEnum.AGENT || (kind == ConfigKindEnum.FLOW && row.workflowVersion() != null)) {
            actions.add("use");
        }
        result.put("allowedActions",actions);
        return result;
    }

    private static ConfigDraftCommand draft(ConfigKindEnum kind, JsonNode body, boolean update) {
        if (!body.isObject() || !body.path("data").isObject()) {
            throw invalid("Configuration data is invalid");
        }
        long version = update ? version(body) : 0;
        String name = string(body.get("name"),120,true,"Name");
        JsonNode data = body.path("data");
        return switch (kind) {
            case REQUIREMENT -> {
                if (!data.has("description")) {
                    throw invalid("Please provide the requirement description field");
                }
                yield new ConfigDraftCommand(name,version,uuid(data.get("projectId"),"project"),
                        optional(data.get("description"),16000,"Requirement description"),null,null,null,null);
            }
            case FLOW -> {
                yield new ConfigDraftCommand(name,version,null,null,null,null,null,WorkflowGraphConverter.parse(data));
            }
            case AGENT -> {
                if (!data.hasNonNull("description")) {
                    throw invalid("Please provide Agent description");
                }
                yield new ConfigDraftCommand(name,version,null,string(data.get("description"),8000,false,"Agent Description"),
                        string(data.get("roleKey"),150,true,"Role ID"),optional(data.get("skillRef"),150,"Skill"),workspaceAccess(data),null);
            }
        };
    }

    private static String workspaceAccess(JsonNode data) {
        if (!data.has("workspaceAccess")) return null;
        String access = string(data.get("workspaceAccess"),20,true,"Workspace access");
        if (!Set.of("read_only", "write", "legacy").contains(access)) throw invalid("Invalid workspace access");
        return access;
    }

    private static ChangeOwnerCommand ownershipCommand(JsonNode body) {
        if (!body.isObject()) {
            throw invalid("The person in charge's request is invalid");
        }
        long version = version(body);
        String action = body.path("action").asText();
        return switch (action) {
            case "add_deputy","transfer" -> {
                JsonNode username = body.path("username");
                if (body.size() != 3 || !username.isTextual() || !USERNAME.matcher(username.textValue()).matches()) {
                    throw invalid("Please enter full username");
                }
                yield new ChangeOwnerCommand(action,version,username.textValue().toLowerCase(Locale.ROOT),null);
            }
            case "remove_deputy" -> {
                if (body.size() != 3) {
                    throw invalid("The request of the deputy director is invalid");
                }
                yield new ChangeOwnerCommand(action,version,null,uuid(body.get("userId"),"Co-owner"));
            }
            default -> throw invalid("The person in charge's operation is invalid");
        };
    }

    private static long version(JsonNode body) {
        JsonNode version = body.path("expectedVersion");
        if (!version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() < 1) {
            throw invalid("Invalid configuration version");
        }
        return version.longValue();
    }

    private static void requireVersion(ConfigHeaderRecord header, long version) {
        if (version != header.version()) {
            throw new ApiException(409,"STALE_VERSION","The configuration has been updated, please refresh before submitting.",
                    Map.of("currentVersion",header.version()));
        }
    }

    private static String optional(JsonNode value, int max, String label) {
        return value == null || value.isNull() ? null : string(value,max,false,label);
    }

    private static String string(JsonNode value, int max, boolean trim, String label) {
        if (value == null || !value.isTextual()) {
            throw invalid(label + "invalid");
        }
        String text = trim ? value.textValue().strip() : value.textValue();
        if ((trim && text.isBlank()) || text.codePointCount(0,text.length()) > max || text.indexOf(0) >= 0) {
            throw invalid(label + "invalid");
        }
        return text;
    }

    private static UUID uuid(JsonNode value, String label) {
        try {
            if (value == null || !value.isTextual()) {
                throw invalid(label + "invalid");
            }
            UUID id = UUID.fromString(value.textValue());
            if (!id.toString().equalsIgnoreCase(value.textValue())) {
                throw invalid(label + "invalid");
            }
            return id;
        } catch (IllegalArgumentException invalidId) {
            throw invalid(label + "invalid");
        }
    }

    private static String search(String query) {
        if (query == null) {
            return "";
        }
        String normalized = query.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > 200 || normalized.indexOf(0) >= 0) {
            throw invalid("Invalid search term");
        }
        return normalized;
    }

    private static String nameKey(String name) {
        String key = Normalizer.normalize(name,Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
        if (key.isBlank()) {
            throw invalid("Invalid name");
        }
        return key;
    }

    private static String scope(Object... parts) {
        StringBuilder scope = new StringBuilder();
        for (Object part : parts) {
            String value = part == null ? "" : part.toString();
            scope.append(value.length()).append(':').append(value);
        }
        return scope.toString();
    }

    private static int boundedSize(Integer size, boolean strict) {
        if (size == null) {
            return 25;
        }
        if (size < 1 || (strict && size > 100)) {
            throw invalid("Invalid paging size");
        }
        return Math.min(size,100);
    }

    private static ApiException invalid(String message) {
        return new ApiException(400,"INVALID_REQUEST",message);
    }

    private static ApiException forbidden() {
        return new ApiException(403,"FORBIDDEN","The current account does not have this operation permission");
    }

    private static ApiException notFound() {
        return new ApiException(404,"NOT_FOUND","Configuration does not exist or is inaccessible");
    }

    private static ApiException memberUnavailable() {
        return new ApiException(404,"MEMBER_UNAVAILABLE","This user is unavailable");
    }
}
