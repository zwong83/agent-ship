package agentship.platform.runtime.application.service.impl;

import agentship.platform.device.api.RunDeviceService;
import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.api.RunDetailsRecord;
import agentship.platform.runtime.application.port.GitPreparationQuery;
import agentship.platform.runtime.application.port.RunReadRepository;
import agentship.platform.runtime.application.query.AgentRunStatus;
import agentship.platform.runtime.application.query.GitStatusMessages;
import agentship.platform.runtime.application.query.RunCursor;
import agentship.platform.runtime.application.service.RunReadService;
import agentship.platform.runtime.domain.policy.GitPlanPolicy;
import agentship.platform.runtime.model.record.RunCursorPositionRecord;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.exception.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class RunReadServiceImpl implements RunReadService {
    private final RunReadRepository repository;
    private final RunDeviceService devices;
    private final RunCursor cursors;
    private final GitPreparationQuery gitPreparation;
    RunReadServiceImpl(RunReadRepository repository,RunDeviceService devices,RunCursor cursors,GitPreparationQuery gitPreparation) {
        this.repository=repository; this.devices=devices; this.cursors=cursors; this.gitPreparation=gitPreparation;
    }

    @Override
    public Map<String,Object> list(ActorRecord actor,UUID project,String query,String cursor,Integer requestedSize) {
        int size=requestedSize==null?30:requestedSize;
        String search=query==null?"":query.strip();
        if(size<1 || size>100 || search.codePointCount(0,search.length())>120 || search.indexOf(0)>=0) throw ApiException.invalid();
        String scope=actor.id()+"|"+project+"|"+search;
        var position=cursors.decode(cursor,scope);
        var args=new Parameters("actor",actor.id()).with("limit",size+1);
        if(project!=null) { args.with("project",project); }
        if(!search.isEmpty()) {
            args.with("query","%"+search.replace("!","!!").replace("%","!%").replace("_","!_")+"%");
        }
        if(position!=null) { args.with("after",position.id()); }

        var rows=repository.list(args);
        List<Map<String,Object>> items=new ArrayList<>();
        rows.stream().limit(size).forEach(row->items.add(summary(row)));
        String next=rows.size()>size?cursors.encode(scope,new RunCursorPositionRecord("",(UUID)rows.get(size-1).get("id"))):null;
        Map<String,Object> page=new LinkedHashMap<>(); page.put("items",items); page.put("nextCursor",next);
        return page;
    }

    @Override
    public RunDetailsRecord detail(ActorRecord actor,UUID id) {
        var row=authorizedRun(actor,id);
        Map<String,Object> result=summary(row);
        result.put("initiatorId",row.get("initiator_id"));
        result.put("requirementRevision",row.get("current_revision"));
        result.put("sourceRequirementVersion",row.get("requirement_version"));
        Map<UUID, Map<String, Object>> displayedArtifacts = new LinkedHashMap<>();
        result.put("stages",stages(row, displayedArtifacts));
        Boolean canOperate=repository.canChat(Map.of("run",id,"actor",actor.id()));
        var actions=new ArrayList<>(List.of("view"));
        if(Boolean.TRUE.equals(canOperate)) actions.add("open_repair_control");
        if("completed".equals(row.get("state")) && actor.id().equals(row.get("current_owner")) && actor.id().equals(row.get("initiator_id"))) {
            actions.add("archive_deliverable");
        }
        result.put("allowedActions",actions);
        result.put("eventsCursor",eventCursor(actor,id,((Number)row.get("state_version")).longValue()));
        result.put("gitPlan",GitPlanPolicy.projection(row));
        var preparation=gitPreparation.read(row);
        if(preparation!=null) result.put("gitPreparation",preparation);
        if(row.get("reason_code")!=null) {
            result.put("blockerCode",row.get("reason_code"));
            result.put("blocker",message((String)row.get("reason_code")));
        }
        // A plan is not an executed Git context. Expose commits only after a worker has recorded them.
        if(row.get("base_commit")!=null) {
            result.put("git",Map.of("repository",Map.of("provider",row.get("provider"),"repositoryId",row.get("provider_repository_id"),
                    "displayName",row.get("repository_name"),"defaultBranch",row.get("git_default_branch")),"baseBranch",row.get("base_branch"),
                    "workBranch",row.get("work_branch"),"baseCommit",row.get("base_commit"),"headCommit",row.get("base_commit")));
        }
        return new RunDetailsRecord(result, displayedArtifacts);
    }

    @Override
    public Map<String,Object> events(ActorRecord actor, UUID id, String cursor, Integer size) {
        if(size!=null && (size<1 || size>100)) throw ApiException.invalid();
        var run=authorizedRun(actor,id);
        long version=((Number)run.get("state_version")).longValue();
        var position=cursors.decode(cursor,eventScope(actor,id));
        long previous=position==null?0:Long.parseLong(position.name());
        if(previous>version) throw new ApiException(410,"CURSOR_EXPIRED","The running progress has been updated, please read again. ");
        List<Map<String,Object>> items=previous==version?List.of():List.of(Map.of(
                "sequence",version,"runVersion",version,"kind","run_changed","time",Instant.now().toString()));
        return Map.of("items",items,"nextCursor",eventCursor(actor,id,version));
    }

    private Map<String,Object> authorizedRun(ActorRecord actor, UUID id) {
        var rows=repository.authorizedRun(Map.of("actor",actor.id(),"id",id));
        if(rows.isEmpty()) throw new ApiException(404,"NOT_FOUND","Run does not exist or does not have access rights");
        return rows.getFirst();
    }

    private static String eventScope(ActorRecord actor, UUID id) { return "events|"+actor.id()+"|"+id; }

    private String eventCursor(ActorRecord actor, UUID id, long version) {
        return cursors.encode(eventScope(actor,id),new RunCursorPositionRecord(Long.toString(version),id));
    }

    private Map<String,Object> summary(Map<String,Object> row) {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("id",row.get("id")); value.put("projectId",row.get("project_id"));
        value.put("requirementId",row.get("requirement_id")); value.put("requirementName",row.get("title"));
        value.put("workType",row.get("work_type")); value.put("workflowId",row.get("workflow_id"));
        value.put("workflowVersion",row.get("workflow_version")); value.put("state",row.get("state"));
        value.put("mode",row.get("mode")); value.put("version",row.get("state_version"));
        value.put("deviceStatus",devices.status((UUID)row.get("device_id")));
        return value;
    }

    private List<Map<String,Object>> stages(Map<String,Object> run, Map<UUID, Map<String, Object>> displayedArtifacts) {
        var args=new Parameters("run",run.get("id")).with("workflow",run.get("workflow_id"))
                .with("version",run.get("workflow_version"));
        var tasks=tasks(args);
        var artifacts=artifacts(args);
        var dependencies=dependencies(args);
        var checkHistory=checkHistory(args);
        var stages=repository.stages(args);
        List<Map<String,Object>> result=new ArrayList<>();
        for(var stage:stages) {
            args.with("stage",stage.get("stage_id"));
            var nodes=repository.nodes(args);
            List<Map<String,Object>> projected=new ArrayList<>();
            for(var node:nodes) {
                Map<String,Object> item=new LinkedHashMap<>();
                item.put("nodeId",node.get("node_id")); item.put("wave",node.get("wave")); item.put("name",node.get("name"));
                item.put("type",node.get("kind")); item.put("state",node.get("state"));
                UUID execution=(UUID)node.get("execution_id");
                List<Map<String,Object>> nodeTasks=tasks.getOrDefault(execution,List.of());
                List<Map<String,Object>> nodeArtifacts=artifacts.getOrDefault(execution,List.of());
                for (var artifact : nodeArtifacts) displayedArtifacts.put((UUID) artifact.get("id"), artifact);
                item.put("tasks",nodeTasks);
                item.put("artifactIds",nodeArtifacts.stream().map(value->value.get("id")).toList());
                item.put("artifacts",nodeArtifacts);
                item.put("dependencies",dependencies.getOrDefault(node.get("node_id"),List.of()));
                if(node.get("agent_order")!=null) item.put("agentOrder",node.get("agent_order"));
                if(node.get("check_state")!=null) item.put("check",Map.of(
                        "originalCheckNodeId",node.get("node_id"),"checkWave",node.get("current_wave"),
                        "automaticRepairCount",node.get("automatic_repair_count"),"automaticRepairLimit",node.get("automatic_repair_limit"),
                        "manualRepairCount",node.get("manual_repair_count"),"status",node.get("check_state"),
                        "history",checkHistory.getOrDefault(node.get("node_id"),List.of())));
                if(node.get("check_reason") instanceof String reason) item.put("reason",message(reason));
                else nodeTasks.stream().map(task->task.get("reason")).filter(java.util.Objects::nonNull)
                        .findFirst().ifPresent(reason->item.put("reason",reason));
                item.put("selectedRoles",roles(args.with("node",node.get("node_id")),(String)node.get("agent_order")));
                item.put("inputRequirementRevision",node.get("started_at")==null?null:node.get("requirement_revision"));
                item.put("basedOnOlderRequirementRevision",node.get("started_at")!=null &&
                        ((Number)node.get("requirement_revision")).longValue()<((Number)run.get("current_revision")).longValue());
                projected.add(item);
            }
            result.add(Map.of("id",stage.get("stage_id"),"name",stage.get("name"),"nodes",projected));
        }
        return result;
    }

    private Map<UUID,List<Map<String,Object>>> checkHistory(Parameters args) {
        Map<UUID,List<Map<String,Object>>> grouped=new LinkedHashMap<>();
        for(var row:repository.checkHistory(args)) {
            Map<String,Object> wave=new LinkedHashMap<>();
            wave.put("wave",row.get("wave")); wave.put("outcome",row.get("outcome"));
            if(row.get("checked_commit")!=null) wave.put("testedCommit",row.get("checked_commit"));
            if(row.get("completed_at") instanceof Timestamp stamp) wave.put("completedAt",stamp.toInstant().toString());
            if(row.get("round_number")!=null) wave.put("repairRound",Map.of("number",row.get("round_number"),
                    "kind",row.get("kind"),"state",row.get("round_state")));
            grouped.computeIfAbsent((UUID)row.get("check_node_id"),key->new ArrayList<>()).add(wave);
        }
        return grouped;
    }

    private Map<UUID,List<UUID>> dependencies(Parameters args) {
        Map<UUID,List<UUID>> grouped=new LinkedHashMap<>();
        for(var row:repository.dependencies(args)) {
            grouped.computeIfAbsent((UUID)row.get("node_id"),key->new ArrayList<>()).add((UUID)row.get("prerequisite_node_id"));
        }
        return grouped;
    }

    private Map<UUID,List<Map<String,Object>>> tasks(Parameters args) {
        Map<UUID,List<Map<String,Object>>> grouped=new LinkedHashMap<>();
        for(var row:repository.tasks(args)) {
            Map<String,Object> task=new LinkedHashMap<>();
            task.put("taskId",row.get("id")); task.put("state",row.get("state")); task.put("kind",row.get("kind"));
            task.put("attemptNumber",row.get("current_attempt")); task.put("roleId",row.get("role_key"));
            task.put("roleDisplayName",row.get("display_name"));
            if(row.get("reason_code") instanceof String reason) {
                task.put("reasonCode",reason); task.put("reason",message(reason));
            }
            if(row.get("disposition")!=null) task.put("disposition",row.get("disposition"));
            grouped.computeIfAbsent((UUID)row.get("execution_id"),key->new ArrayList<>()).add(task);
        }
        return grouped;
    }

    private Map<UUID,List<Map<String,Object>>> artifacts(Parameters args) {
        Map<UUID,List<Map<String,Object>>> grouped=new LinkedHashMap<>();
        for(var row:repository.artifacts(args)) {
            Map<String,Object> artifact=new LinkedHashMap<>();
            artifact.put("id",row.get("id")); artifact.put("kind",row.get("kind")); artifact.put("runId",row.get("run_id"));
            artifact.put("nodeId",row.get("node_id")); artifact.put("wave",row.get("wave"));
            artifact.put("attemptId",row.get("attempt_id")); artifact.put("requirementRevision",row.get("requirement_revision"));
            artifact.put("mode",row.get("mode")); artifact.put("title",row.get("title")); artifact.put("sourceRef",row.get("source_ref"));
            artifact.put("createdAt",((Timestamp)row.get("created_at")).toInstant().toString());
            if(row.get("commit_id")!=null) artifact.put("commit",row.get("commit_id"));
            if(row.get("provider_repository_id")!=null) artifact.put("repositoryId",row.get("provider_repository_id"));
            if(row.get("work_branch")!=null) artifact.put("workBranch",row.get("work_branch"));
            if(row.get("content_digest") instanceof byte[] bytes) artifact.put("contentDigest","sha256:"+HexFormat.of().formatHex(bytes));
            grouped.computeIfAbsent((UUID)row.get("execution_id"),key->new ArrayList<>()).add(artifact);
        }
        return grouped;
    }

    private static String message(String code) {
        String agentMessage=AgentRunStatus.message(code);
        return agentMessage==null?GitStatusMessages.message(code):agentMessage;
    }

    private List<Map<String,Object>> roles(Parameters args,String order) {
        return repository.roles(args).stream().map(row -> {
            Map<String,Object> role=new LinkedHashMap<>();
            role.put("roleId",row.roleKey()); role.put("agentId",row.agentId());
            role.put("agentVersion",row.agentVersion()); role.put("displayName",row.displayName());
            boolean coordinator=row.role().equals("coordinator");
            role.put("kind",coordinator?"coordinator":"agent");
            role.put("sequence",!coordinator && "serial".equals(order)?row.ordinal():null);
            return role;
        }).toList();
    }
}
