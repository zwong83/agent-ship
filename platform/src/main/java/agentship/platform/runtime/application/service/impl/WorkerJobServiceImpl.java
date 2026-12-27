package agentship.platform.runtime.application.service.impl;

import agentship.platform.device.api.WorkerDeviceRepository;
import agentship.platform.runtime.application.service.AgentJobService;
import agentship.platform.runtime.application.service.GitOperationService;
import agentship.platform.runtime.application.service.NodeSchedulingService;
import agentship.platform.runtime.application.service.WorkerJobService;
import agentship.platform.runtime.domain.repository.WorkerReceiptRepository;
import agentship.platform.runtime.domain.repository.WorkerTaskRepository;
import agentship.platform.runtime.model.record.TaskContextRecord;
import agentship.platform.runtime.model.record.WorkerTaskCandidateRecord;
import agentship.platform.web.RequestFields;
import agentship.platform.web.exception.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkerJobServiceImpl implements WorkerJobService {
    private final ObjectMapper mapper;
    private final WorkerTaskRepository tasks;
    private final WorkerReceiptRepository receipts;
    private final WorkerDeviceRepository devices;
    private final GitOperationService operations;
    private final NodeSchedulingService scheduler;
    private final AgentJobService agentTasks;
    public WorkerJobServiceImpl(ObjectMapper mapper, WorkerTaskRepository tasks, WorkerReceiptRepository receipts, WorkerDeviceRepository devices,GitOperationService operations,NodeSchedulingService scheduler,AgentJobService agentTasks) {
        this.mapper = mapper; this.tasks = tasks; this.receipts = receipts; this.devices = devices; this.operations=operations; this.scheduler=scheduler; this.agentTasks=agentTasks;
    }

    @Override
    @Transactional
    public Map<String,Object> poll(String authorization,JsonNode body) {
        var device=devices.authenticate(authorization);
        if(!"1".equals(RequestFields.text(body,"protocolVersion",8))) throw RequestFields.conflict("PROTOCOL_MISMATCH","Please update the local program");
        String status=RequestFields.text(body,"codexStatus",20);
        if(!Set.of("available","unavailable","unknown","not_required").contains(status)
                || device.mode().equals("demo")!=status.equals("not_required")) throw ApiException.invalid();
        int slots=(int)RequestFields.number(body,"availableSlots",0,4);
        if(body.has("acceptsAgentJobs") && !body.path("acceptsAgentJobs").isBoolean()) throw ApiException.invalid();
        boolean acceptsAgents=body.path("acceptsAgentJobs").asBoolean();
        boolean available=device.mode().equals("demo") || status.equals("available");
        // A pre-upgrade GitHub worker could otherwise create a public repository for a private plan.
        if (device.mode().equals("codex") && !body.path("privateRepositoryCreation").booleanValue()) {
            throw RequestFields.conflict("PROTOCOL_MISMATCH","Update the worker before starting private GitHub repositories.");
        }
        JsonNode active=body.get("active");
        if(active==null || !active.isArray() || active.size()>32) throw ApiException.invalid();
        Map<UUID,JsonNode> renewals=new LinkedHashMap<>();
        for(var lease:active) {
            UUID id=RequestFields.id(lease,"taskId"); RequestFields.id(lease,"attemptId"); RequestFields.number(lease,"epoch",1,Long.MAX_VALUE);
            if(renewals.put(id,lease)!=null) throw ApiException.invalid();
        }
        if(acceptsAgents && slots>0 && available) scheduler.initialize(device);
        List<Map<String,Object>> renewed=new ArrayList<>(),jobs=new ArrayList<>(),inbox=new ArrayList<>();
        Map<UUID, WorkerTaskCandidateRecord> ordered = new LinkedHashMap<>();
        for (var candidate : tasks.candidates(device.id(), acceptsAgents)) ordered.put(candidate.id(), candidate);
        for (UUID task : renewals.keySet()) {
            var candidate = tasks.renewal(device.id(), task, acceptsAgents);
            if (candidate != null) ordered.put(task, candidate);
        }
        boolean gitOccupied = acceptsAgents && renewals.keySet().stream().anyMatch(task -> {
            var candidate = ordered.get(task);
            return candidate != null && candidate.isGit();
        });
        var sorted = ordered.values().stream()
                .sorted(Comparator.comparing((WorkerTaskCandidateRecord task) -> task.requirement().toString())
                        .thenComparing(task -> task.run().toString())
                        .thenComparingInt(WorkerTaskCandidateRecord::stage)
                        .thenComparingInt(WorkerTaskCandidateRecord::node)
                        .thenComparingInt(WorkerTaskCandidateRecord::role)
                        .thenComparing(task -> task.id().toString())).toList();
        for(var candidate:sorted) {
            UUID task=candidate.id();
            if(!renewals.containsKey(task) && (jobs.size()>=slots || !available || gitOccupied && candidate.isGit())) continue;
            var context=tasks.lock(device.id(),task,true);
            if(context==null) continue;
            if(renewals.containsKey(task)) {
                try {
                    fence(context,renewals.get(task));
                    Instant deadline=Instant.now().plusSeconds(60);
                    tasks.renew(context, deadline);
                    renewed.add(Map.of("taskId",task,"epoch",context.epoch(),"deadlineAt",deadline.toString()));
                    if(!context.isGit()) inbox.addAll(agentTasks.inbox(context));
                } catch(ApiException stale) {
                    if(!stale.code().equals("STALE_LEASE")) throw stale;
                }
                continue;
            }
            if(!claimable(context) || !context.isGit() && !agentTasks.claimable(context)) continue;
            if(context.isGit()) {
                try { operations.ensure(context); }
                catch(ApiException conflict) {
                    if(!conflict.code().equals("GIT_TARGET_CONFLICT")) throw conflict;
                    tasks.attention(context,"GIT_TARGET_CONFLICT"); continue;
                }
            }
            long epoch = tasks.nextEpoch();
            Instant deadline = Instant.now().plusSeconds(60);
            tasks.lease(context, epoch, deadline);
            if(context.isGit()) {
                jobs.add(operations.dispatch(context, epoch, deadline));
                gitOccupied=acceptsAgents;
            } else {
                jobs.add(agentTasks.dispatch(context,epoch,deadline));
                inbox.addAll(agentTasks.inbox(context));
            }
        }
        // Heartbeats take the device write lock only after configuration/run/task locks.
        devices.heartbeat(device.id(), status);
        return Map.of("jobs",jobs,"renewed",renewed,"inbox",inbox,"pollAfterMillis",10_000);
    }

    @Override
    @Transactional
    public Map<String,Object> authorize(String authorization,UUID task,String key,JsonNode body) {
        var context=tasks.lock(devices.authenticate(authorization).id(),task,false);
        if(!context.isGit()) throw new ApiException(403,"EXTERNAL_SCOPE_DENIED","The current task does not allow Git external writes");
        if(!task.equals(RequestFields.id(body,"taskId"))) throw ApiException.invalid();
        fence(context,body);
        String scope="git:authorize:"+task;
        UUID prior=reserve(context,scope,key,body);
        var result=operations.authorize(context,body);
        if(prior==null) receipts.finish(context.deviceId(),scope,key,"external_operation",operations.operationId(RequestFields.text(body,"operationKey",300)));
        return result;
    }

    @Override
    @Transactional
    public Map<String,Object> event(String authorization,UUID task,String key,JsonNode body) {
        var context=tasks.lock(devices.authenticate(authorization).id(),task,false);
        String scope=(context.isGit()?"git:event:":"agent:event:")+task;
        UUID prior=reserve(context,scope,key,body);
        if(prior!=null) return Map.of("accepted",true,"duplicate",true,"receiptId",prior);
        fence(context,body);
        long sequence=RequestFields.number(body,"sequence",1,Long.MAX_VALUE);
        if(sequence!=((Number)context.attempt().get("last_event_sequence")).longValue()+1) throw RequestFields.conflict("EVENT_SEQUENCE_GAP","Task events must be submitted in order");
        String type=RequestFields.text(body,"type",30);
        JsonNode result=body.get("result");
        if(result==null || !result.isObject() || !Set.of("progress","complete","failure","question","message").contains(type)) throw ApiException.invalid();
        UUID receipt=UUID.randomUUID();
        tasks.recordEvent(context, receipt, sequence, type, key);
        if(!context.isGit()) {
            agentTasks.event(context,type,result,receipt);
        } else if(type.equals("progress")) {
            if(result.has("external")) operations.observation(context,result.get("external"));
            String checkpoint=RequestFields.json(mapper,result);
            if(checkpoint.length()>32_768) throw ApiException.invalid();
            tasks.saveGitProgress(context, checkpoint);
        } else if(type.equals("complete")) {
            if(!result.path("artifacts").isArray() || !result.path("artifacts").isEmpty() || !result.has("external")) throw ApiException.invalid();
            operations.complete(context,result.get("external"));
            tasks.succeed(context);
        } else if(type.equals("failure")) {
            tasks.attention(context, operations.failureReason(context, result));
        } else throw ApiException.invalid();
        tasks.eventAccepted(context, sequence);
        receipts.finish(context.deviceId(),scope,key,"task_event",receipt);
        return Map.of("accepted",true,"duplicate",false,"receiptId",receipt);
    }

    private static void fence(TaskContextRecord context, JsonNode body) {
        if (!RequestFields.id(body, "attemptId").equals(context.attempt().get("attempt_id"))
                || context.attempt().get("lease_epoch") == null || RequestFields.number(body, "epoch", 1, Long.MAX_VALUE) != context.epoch()
                || !Set.of("leased", "running").contains(context.attempt().get("state"))
                || !((Timestamp) context.attempt().get("lease_deadline")).toInstant().isAfter(Instant.now())
                || context.run().get("finished_at") != null) {
            throw RequestFields.conflict("STALE_LEASE", "The task lease has expired, please claim the task again");
        }
    }

    private UUID reserve(TaskContextRecord context, String scope, String key, JsonNode body) {
        if (key == null || key.isBlank() || key.length() > 200 || key.indexOf(0) >= 0) throw ApiException.invalid();
        return receipts.reserve(context.deviceId(), scope, key, RequestFields.digest(mapper, body));
    }

    private boolean claimable(TaskContextRecord context) {
        String state=(String)context.attempt().get("state");
        if(context.run().get("finished_at")!=null) return false;
        if(state.equals("queued")) return !((Timestamp)context.attempt().get("available_at")).toInstant().isAfter(Instant.now());
        if(Set.of("leased","running").contains(state)) return !((Timestamp)context.attempt().get("lease_deadline")).toInstant().isAfter(Instant.now());
        return state.equals("needs_attention") && "GIT_OUTCOME_UNKNOWN".equals(context.attempt().get("reason_code"))
                && !((Timestamp)context.attempt().get("available_at")).toInstant().isAfter(Instant.now());
    }
}
