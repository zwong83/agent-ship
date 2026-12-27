package agentship.platform.runtime.application.service.impl;

import agentship.platform.device.api.DeviceBindingRecord;
import agentship.platform.device.api.RunDeviceService;
import agentship.platform.identity.api.BrowserSessionRepository;
import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.api.RunDetailsRecord;
import agentship.platform.runtime.application.command.RunStartCommand;
import agentship.platform.runtime.application.converter.RunStartConverter;
import agentship.platform.runtime.application.port.RunLaunchRepository;
import agentship.platform.runtime.application.service.RunReadService;
import agentship.platform.runtime.application.service.RunService;
import agentship.platform.runtime.domain.policy.GitPlanPolicy;
import agentship.platform.runtime.domain.repository.GitStartGrantRepository;
import agentship.platform.runtime.model.record.RepositoryIntentRecord;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.exception.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RunServiceImpl implements RunService {
    private final RunLaunchRepository repository;
    private final RunDeviceService devices;
    private final BrowserSessionRepository sessions;
    private final ObjectMapper mapper;
    private final RunReadService read;
    private final GitStartGrantRepository gitGrants;

    RunServiceImpl(RunLaunchRepository repository, RunDeviceService devices, ObjectMapper mapper, RunReadService read,
               GitStartGrantRepository gitGrants, BrowserSessionRepository sessions) {
        this.repository=repository; this.devices=devices; this.mapper=mapper; this.read=read; this.gitGrants=gitGrants;
        this.sessions = sessions;
    }

    @Override
    @Transactional
    public Map<String,Object> start(ActorRecord actor, JsonNode body, String key, String origin, String requestId) {
        RunStartCommand command=RunStartConverter.parse(body);
        if (key.isBlank() || key.length()>200 || key.indexOf(0)>=0) throw ApiException.invalid();
        session(actor);
        byte[] digest=fingerprint(command);
        var receiptArgs=new Parameters("actor",actor.id()).with("key",key).with("digest",digest);
        int reserved=repository.reserve(receiptArgs);
        if (reserved==0) {
            var receipt=repository.receipt(receiptArgs);
            if (!MessageDigest.isEqual(digest,(byte[])receipt.get("request_digest"))) {
                throw new ApiException(409,"IDEMPOTENCY_CONFLICT","The same commit ID cannot be used for different startup content");
            }
            // A lost response can be retried after its challenge was consumed, but revoked start rights never revive.
            lockRequirement(actor,command.requirementId());
            session(actor);
            return receipt((UUID)receipt.get("result_id"));
        }
        var requirement=lockRequirement(actor,command.requirementId());
        if (((Number)requirement.get("version")).longValue()!=command.requirementVersion()) stale();
        lockWorkflow(actor,command);
        recheckAgents(actor,command);
        session(actor);
        var binding=devices.consumeProof(actor,command.deviceProof(),origin);
        validateRequirement(requirement,command,binding);
        UUID run=UUID.randomUUID();
        RepositoryIntentRecord intent = requirement.get("repository_id")==null
                ? repositoryIntent(command, binding, run) : new RepositoryIntentRecord(null,null);
        var args=new Parameters(requirement).with("id",run).with("actor",actor.id())
                .with("requirement",command.requirementId()).with("requirementVersion",command.requirementVersion())
                .with("workflow",command.workflowId()).with("workflowVersion",command.workflowVersion())
                .with("device",binding.id()).with("mode",binding.mode()).with("type",command.workType())
                .with("namespace",intent.namespace()).with("repositoryKey",intent.key())
                .with("task",UUID.randomUUID()).with("attempt",UUID.randomUUID());
        repository.createRun(args);
        repository.createRevision(args);
        var nodes=repository.nodes(args);
        for (UUID node:nodes) {
            repository.createExecution(args.with("execution",UUID.randomUUID()).with("node",node));
        }
        repository.createTask(args);
        repository.createAttempt(args);
        repository.finishReceipt(receiptArgs.with("run",run));
        repository.audit(args.with("audit",UUID.randomUUID()).with("request",requestId));
        gitGrants.grant(run,actor.id());
        return receipt(run);
    }

    @Override
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> list(ActorRecord actor,UUID project,String query,String cursor,Integer pageSize) {
        session(actor);
        return read.list(actor,project,query,cursor,pageSize);
    }

    @Override
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public RunDetailsRecord detail(ActorRecord actor,UUID id) {
        session(actor);
        return read.detail(actor,id);
    }

    @Override
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> events(ActorRecord actor,UUID id,String cursor,Integer pageSize) {
        session(actor);
        return read.events(actor,id,cursor,pageSize);
    }

    private Map<String,Object> lockRequirement(ActorRecord actor,UUID requirement) {
        var rows=repository.lockRequirement(Map.of("id",requirement));
        if(rows.isEmpty()) throw new ApiException(404,"NOT_FOUND","The requirement does not exist or there is no access rights");
        var value=rows.getFirst();
        if(!actor.id().equals(value.get("owner_id"))) {
            Boolean deputy=repository.isDeputy(Map.of("id",requirement,"actor",actor.id()));
            if(!Boolean.TRUE.equals(deputy)) throw new ApiException(404,"NOT_FOUND","The requirement does not exist or there is no access rights");
            throw new ApiException(403,"FORBIDDEN","Only the person in charge of the current demand can start the operation");
        }
        return value;
    }

    private void lockWorkflow(ActorRecord actor,RunStartCommand command) {
        var args=Map.of("workflow",command.workflowId(),"actor",actor.id());
        var rows=repository.lockWorkflow(args);
        if(rows.isEmpty() || !Boolean.TRUE.equals(repository.canUseWorkflow(args))) {
            throw new ApiException(403,"FORBIDDEN","The selected process is not available, please select again");
        }
        Long version=repository.latestVersion(args);
        if(version==null || version!=command.workflowVersion()) stale();
        Integer publications=repository.publicationCount(Map.of("workflow",command.workflowId(),"version",command.workflowVersion()));
        if(publications!=null && publications>0) throw new ApiException(409,"ACTION_NOT_ALLOWED","The development environment does not currently support the official release process.");
    }

    private void recheckAgents(ActorRecord actor,RunStartCommand command) {
        var args=Map.of("workflow",command.workflowId(),"version",command.workflowVersion(),"actor",actor.id());
        var agents=repository.agents(args);
        for(UUID agent:agents) {
            if(agent==null) throw new ApiException(403,"AGENT_UNAVAILABLE","There is an unavailable Agent in the process. Please adjust the process and try again.");
            var access=Map.of("id",agent,"actor",actor.id());
            repository.lockAgent(access);
            if(!Boolean.TRUE.equals(repository.canUseAgent(access))) {
                throw new ApiException(403,"AGENT_UNAVAILABLE","There is an unavailable Agent in the process. Please adjust the process and try again.");
            }
        }
    }

    // The requirement lock serializes launch with both competing starts and Git receipts.
    // An uncertain write must retain its original key for read-only reconciliation.
    private RepositoryIntentRecord repositoryIntent(RunStartCommand command, DeviceBindingRecord binding, UUID run) {
        UUID requirement = command.requirementId();
        String key = GitPlanPolicy.repositoryKey(binding.mode(), requirement, binding.id());
        var previous = repository.repositoryIntent(Map.of("requirement",requirement,"mode",binding.mode(),"device",binding.id()));
        String namespace = command.githubNamespace();
        if (!previous.isEmpty()) {
            var last = previous.getFirst();
            key = "failed".equals(last.get("state")) ? key + ":retry:" + run : (String)last.get("repository_operation_key");
            // Legacy demo runs used the entered namespace as part of the local repository name.
            if ("demo".equals(binding.mode()) && namespace==null) namespace=(String)last.get("github_namespace");
        }
        if ("demo".equals(binding.mode()) && namespace==null) namespace="demo";
        return new RepositoryIntentRecord(key,namespace);
    }

    private void validateRequirement(Map<String,Object> requirement,RunStartCommand command,DeviceBindingRecord binding) {
        boolean linked=requirement.get("repository_id")!=null;
        if(!linked && !command.workType().equals("feature")) {
            throw new ApiException(400,"INVALID_REQUEST","Choose Feature for a requirement without a repository.");
        }
        if (!linked && binding.mode().equals("codex") && command.githubNamespace()==null) {
            throw new ApiException(400,"INVALID_REQUEST","Enter the GitHub user or organization for the private repository.");
        }
        if (binding.mode().equals("local")) {
            if (linked || command.githubNamespace()!=null) {
                throw new ApiException(400,"INVALID_REQUEST","Local Git requires a separate unlinked requirement without a GitHub namespace.");
            }
            Boolean otherDevice=repository.otherLocalDevice(Map.of("requirement",command.requirementId(),"device",binding.id()));
            if (Boolean.TRUE.equals(otherDevice)) {
                throw new ApiException(409,"LOCAL_REPOSITORY_DEVICE_REQUIRED",
                        "Reconnect the worker that owns this local repository with its original state directory, or create a separate requirement.");
            }
        }
        if(linked && command.githubNamespace()!=null) throw new ApiException(400,"INVALID_REQUEST","This requirement already links to a repository. Remove the GitHub namespace.");
        String description=(String)requirement.get("description");
        if(description==null || description.isBlank()) {
            Boolean deferred=repository.collectsRequirements(Map.of("workflow",command.workflowId(),"version",command.workflowVersion()));
            if(!Boolean.TRUE.equals(deferred)) throw new ApiException(400,"REQUIREMENT_DESCRIPTION_REQUIRED","This process does not have a requirements stage. Please add a requirement description before starting.");
        }
    }

    private void session(ActorRecord actor) {
        sessions.requireActive(actor.id(), actor.sessionId());
    }
    private static Map<String,Object> receipt(UUID run) { return Map.of("runId",run,"state","queued","version",1); }
    private static void stale() { throw new ApiException(409,"VERSION_CONFLICT","The requirement or process has been updated, please refresh and restart"); }

    private byte[] fingerprint(RunStartCommand command) {
        try { return MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(canonical(mapper.valueToTree(command)))); }
        catch(java.security.GeneralSecurityException|com.fasterxml.jackson.core.JsonProcessingException failure) { throw new IllegalStateException(failure); }
    }
    private static Object canonical(JsonNode node) {
        if(node.isObject()) {
            Map<String,Object> values=new TreeMap<>();
            node.fields().forEachRemaining(field->values.put(field.getKey(),canonical(field.getValue())));
            return values;
        }
        if(node.isArray()) { List<Object> values=new ArrayList<>(); node.forEach(item->values.add(canonical(item))); return values; }
        return node;
    }
}
