package agentship.platform.runtime.application.service.impl;

import agentship.platform.catalog.api.RequirementLinkRepository;
import agentship.platform.runtime.application.service.GitOperationService;
import agentship.platform.runtime.domain.policy.GitPlanPolicy;
import agentship.platform.runtime.domain.repository.GitPreparationRepository;
import agentship.platform.runtime.model.record.GitObservationRecord;
import agentship.platform.runtime.model.record.GitOperationRecord;
import agentship.platform.runtime.model.record.TaskContextRecord;
import agentship.platform.web.RequestFields;
import agentship.platform.web.exception.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class GitOperationServiceImpl implements GitOperationService {
    private static final Set<String> SAFE_FAILURES=Set.of("GIT_AUTH_REQUIRED","GIT_PERMISSION_DENIED","GIT_TARGET_CONFLICT",
            "GIT_PROVIDER_UNAVAILABLE","GIT_PREPARATION_FAILED","EXTERNAL_GRANT_REQUIRED","GIT_EVIDENCE_MISMATCH",
            "GIT_REPOSITORY_EMPTY","GIT_NAMESPACE_UNAVAILABLE","GIT_BASE_BRANCH_UNAVAILABLE","GIT_TIMEOUT","GIT_OPERATION_FAILED");
    private final GitPreparationRepository store;
    private final RequirementLinkRepository requirements;
    private final ObjectMapper mapper;

    GitOperationServiceImpl(GitPreparationRepository store, RequirementLinkRepository requirements, ObjectMapper mapper) {
        this.store = store;
        this.requirements = requirements;
        this.mapper = mapper;
    }

    @Override
    public List<GitOperationRecord> ensure(TaskContextRecord context) {
        List<GitOperationRecord> values = new ArrayList<>();
        for (var planned : GitPlanPolicy.operations(context.run())) {
            UUID requirement = (UUID) context.run().get("requirement_id");
            UUID run = "create_repository".equals(planned.effect()) ? null : context.runId();
            var operation = store.ensure(requirement, run, (String) context.run().get("mode"), planned);
            if(!planned.targetId().equals(operation.target())) throw RequestFields.conflict("GIT_TARGET_CONFLICT","The warehouse location for the same requirement is inconsistent with the saved operation. Please confirm manually.");
            values.add(operation);
        }
        return values;
    }
    @Override
    public List<Map<String,Object>> dispatchOperations(TaskContextRecord context) {
        List<Map<String,Object>> values=new ArrayList<>();
        for(var operation:ensure(context)) {
            Map<String,Object> value=new LinkedHashMap<>();
            value.put("operationKey",operation.key()); value.put("effect",operation.effect());
            value.put("targetId",operation.target()); value.put("state",operation.state());
            if(operation.providerResult()!=null) value.put("providerResultId",operation.providerResult());
            values.add(value);
        }
        return values;
    }
    @Override
    public Map<String,Object> authorize(TaskContextRecord context,JsonNode body) {
        String operationKey=RequestFields.text(body,"operationKey",300),effect=RequestFields.text(body,"effect",40),target=RequestFields.text(body,"targetId",500);
        var operation=find(context,operationKey);
        if(!effect.equals(operation.effect()) || !target.equals(operation.target())) throw new ApiException(403,"EXTERNAL_SCOPE_DENIED","The external operation is beyond the scope of this run confirmation.");
        String state=operation.state();
        String decision;
        Instant deadline=Instant.now().plusSeconds(30);
        if(state.equals("intended")) {
            UUID owner = (UUID) context.run().get("current_owner");
            Instant grantDeadline = store.grantDeadline(context.runId(), effect, target, owner);
            if (!context.run().get("initiator_id").equals(owner) || grantDeadline == null) {
                throw new ApiException(403,"EXTERNAL_GRANT_REQUIRED","This Git operation authorization has expired and needs to be reconfirmed by the person in charge.");
            }
            if(grantDeadline.isBefore(deadline)) deadline=grantDeadline;
            decision="dispatch";
        } else if(state.equals("succeeded")) decision="already_succeeded";
        else if(Set.of("dispatching","unknown").contains(state)) decision="reconcile";
        else throw RequestFields.conflict("EXTERNAL_OPERATION_FAILED","The external operation has been confirmed to have failed and requires manual processing.");
        Instant lease=((Timestamp)context.attempt().get("lease_deadline")).toInstant();
        if(lease.isBefore(deadline)) deadline=lease;
        store.associateTask(operation.id(), context.task());
        if ("dispatch".equals(decision)) store.dispatch(operation.id(), context.task(), context.epoch(), deadline);
        return Map.of("operationKey",operationKey,"effect",effect,"expiresAt",deadline.toString(),"decision",decision);
    }

    @Override
    public GitObservationRecord observation(TaskContextRecord context,JsonNode evidence) {
        String key=RequestFields.text(evidence,"operationKey",300),outcome=RequestFields.text(evidence,"outcome",30);
        if(!Set.of("confirmed_success","confirmed_failure","unknown").contains(outcome)) throw ApiException.invalid();
        var operation=find(context,key);
        String effect=operation.effect(),target=operation.target();
        if(!target.equals(RequestFields.text(evidence,"targetId",500)) ||
                !(effect.equals("create_repository")?"repository":"branch").equals(RequestFields.text(evidence,"kind",30))) {
            throw new ApiException(403,"EXTERNAL_SCOPE_DENIED","Git results are inconsistent with task goals");
        }
        Instant observed=RequestFields.instant(evidence,"observedAt");
        if(observed.isAfter(Instant.now().plusSeconds(300))) throw ApiException.invalid();
        if (!store.scopedToTask(operation.id(), context.task()) || operation.state().equals("intended")) throw new ApiException(403,"EXTERNAL_SCOPE_DENIED","This Git operation has not been recorded for the current task");
        String result=evidence.hasNonNull("providerResultId")?RequestFields.text(evidence,"providerResultId",500):null;
        UUID repository=null;
        String branch=null,commit=null;
        if(outcome.equals("confirmed_success")) {
            if(result==null) throw ApiException.invalid();
            JsonNode repo=evidence.get("repository");
            validateRepository(context,repo);
            if(!effect.equals("create_repository")) {
                JsonNode git=evidence.get("git");
                if(git==null || !git.isObject() || !repo.equals(git.get("repository"))) throw ApiException.invalid();
                branch=RequestFields.text(git,"workBranch",250);
                if(!target.equals(GitPlanPolicy.repository(context.run())+"#refs/heads/"+branch)) throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH","Branch evidence doesn't go as planned");
                String expectedBase=effect.equals("create_base_branch") || context.run().get("work_type").equals("hotfix")
                        ?RequestFields.text(repo,"defaultBranch",200):"dev";
                if(!expectedBase.equals(RequestFields.text(git,"baseBranch",200))) throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH","Base branch evidence does not go as planned");
                commit=RequestFields.text(git,"baseCommit",64);
                if(!commit.matches("[0-9a-fA-F]{40}|[0-9a-fA-F]{64}")) throw ApiException.invalid();
                if(!result.equals(commit) || (git.hasNonNull("headCommit") && !commit.equals(RequestFields.text(git,"headCommit",64)))) {
                    throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH","Branch commit evidence is inconsistent");
                }
            }
            if(effect.equals("create_repository") && !result.equals(RequestFields.text(repo,"repositoryId",200))) {
                throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH","Warehouse provider identification is inconsistent");
            }
            repository=repository(repo);
            for(var preceding:ensure(context)) {
                if(preceding.state().equals("succeeded")) {
                    var identities = store.successfulRepositories(preceding.id());
                    if (identities.stream().anyMatch(identity -> !repositoryIdentityEquals(identity, repo))) {
                        throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH","Each Git step must correspond to the same warehouse ID");
                    }
                }
            }
        }
        if(operation.state().equals("succeeded")) {
            var prior = store.confirmedObservation(operation.id());
            if (!outcome.equals("confirmed_success") || !java.util.Objects.equals(repository, prior.repository())
                    || !java.util.Objects.equals(branch, prior.branch()) || !java.util.Objects.equals(commit, prior.commit())) {
                throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH","Confirmed Git results cannot be overwritten by different results");
            }
            return prior;
        }
        if(operation.state().equals("failed")) throw RequestFields.conflict("EXTERNAL_OPERATION_FAILED","This Git operation has been confirmed to have failed");
        var recorded = store.observe(operation.id(), context.task(), target, observed, result,
                new GitObservationRecord(outcome, repository, branch, commit));
        if (outcome.equals("confirmed_success") && effect.equals("create_repository") && context.run().get("mode").equals("codex")) {
            requirements.associate((UUID) context.run().get("requirement_id"), repository);
        }
        return recorded;
    }

    @Override
    public void complete(TaskContextRecord context,JsonNode evidence) {
        var finalEvidence=observation(context,evidence);
        if(!"confirmed_success".equals(finalEvidence.outcome())) throw RequestFields.conflict("GIT_EVIDENCE_REQUIRED","Requires proven evidence of Git success to complete preparation");
        var operations=ensure(context);
        if(operations.stream().anyMatch(op->!op.state().equals("succeeded"))) throw RequestFields.conflict("GIT_EVIDENCE_REQUIRED","All Git preparation steps require evidence of success");
        if(!GitPlanPolicy.workBranch(context.run()).equals(finalEvidence.branch())) throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH","The completion result must correspond to the working branch of this run.");
        JsonNode git=evidence.get("git"),repo=evidence.get("repository");
        store.completeRun(context.runId(), finalEvidence.repository(), RequestFields.text(git, "baseBranch", 200),
                RequestFields.text(git, "workBranch", 250), RequestFields.text(git, "baseCommit", 64),
                RequestFields.text(repo, "defaultBranch", 200));
    }

    private GitOperationRecord find(TaskContextRecord context,String key) {
        return ensure(context).stream().filter(op->key.equals(op.key())).findFirst()
                .orElseThrow(()->new ApiException(403,"EXTERNAL_SCOPE_DENIED","The external operation does not belong to the current Git task"));
    }
    private void validateRepository(TaskContextRecord context,JsonNode repo) {
        String provider=GitPlanPolicy.provider((String)context.run().get("mode"));
        if(repo==null || !provider.equals(RequestFields.text(repo,"provider",20)) || !GitPlanPolicy.repository(context.run()).equalsIgnoreCase(RequestFields.text(repo,"displayName",300))) {
            throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH","Warehouse evidence does not match run mode or target location");
        }
        String id=RequestFields.text(repo,"repositoryId",200),branch=RequestFields.text(repo,"defaultBranch",200);
        if (provider.equals("local") && !id.equals("local:" + GitPlanPolicy.repository(context.run()))) {
            throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH","Local repository identity does not match this requirement.");
        }
        if(provider.equals("github") && !id.matches("[0-9]{1,30}")) throw ApiException.invalid();
        if(!branch.matches("[A-Za-z0-9][A-Za-z0-9._/-]{0,199}") || branch.contains("..") || branch.contains("//") || branch.endsWith("/") || branch.endsWith(".") || branch.endsWith(".lock")) throw ApiException.invalid();
        if(context.run().get("github_namespace")==null && provider.equals("github") && !id.equals(context.run().get("provider_repository_id"))) {
            throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH","The warehouse ID is inconsistent with the warehouse associated with the requirement");
        }
    }
    private boolean repositoryIdentityEquals(UUID id, JsonNode repo) {
        if (id == null) return false;
        var actual = store.repository(id);
        return actual.provider().equals(RequestFields.text(repo, "provider", 20))
                && actual.providerId().equals(RequestFields.text(repo, "repositoryId", 200));
    }

    private UUID repository(JsonNode repo) {
        String provider = RequestFields.text(repo, "provider", 20);
        String remote = RequestFields.text(repo, "repositoryId", 200);
        String name = RequestFields.text(repo, "displayName", 300);
        String branch = RequestFields.text(repo, "defaultBranch", 200);
        var existing = store.ensureRepository(provider, remote, name, branch);
        if (!existing.name().equalsIgnoreCase(name)) {
            throw RequestFields.conflict("GIT_EVIDENCE_MISMATCH", "The warehouse ID has been mapped to other warehouse locations");
        }
        store.defaultBranch(existing.id(), branch);
        return existing.id();
    }

    @Override
    public UUID operationId(String key) {
        return store.operationId(key);
    }

    @Override
    public String failureReason(TaskContextRecord context,JsonNode result) {
        String supplied=RequestFields.text(result,"reasonCode",100);
        RequestFields.text(result,"message",4000);
        if(!result.path("retryable").isBoolean()) throw ApiException.invalid();
        if(result.has("external")) observation(context,result.get("external"));
        var operationsNow=ensure(context);
        boolean unknown=operationsNow.stream().anyMatch(operation->Set.of("dispatching","unknown").contains(operation.state()));
        if(unknown) {
            for(var operation:operationsNow) if(operation.state().equals("dispatching")) {
                store.markUnknown(operation.id());
            }
        }
        String mapped=switch(supplied) {
            case "GITHUB_ACCESS_DENIED"->"GIT_PERMISSION_DENIED";
            case "REPOSITORY_CONFLICT","BRANCH_CONFLICT"->"GIT_TARGET_CONFLICT";
            case "REPOSITORY_EMPTY"->"GIT_REPOSITORY_EMPTY";
            case "GITHUB_NAMESPACE_UNAVAILABLE"->"GIT_NAMESPACE_UNAVAILABLE";
            case "BASE_BRANCH_UNAVAILABLE"->"GIT_BASE_BRANCH_UNAVAILABLE";
            case "GITHUB_OPERATION_FAILED","GITHUB_RESULT_UNKNOWN","GITHUB_RESPONSE_INVALID","REPOSITORY_UNAVAILABLE"->"GIT_PROVIDER_UNAVAILABLE";
            case "GIT_AUTHORIZATION_REJECTED"->"EXTERNAL_GRANT_REQUIRED";
            default->SAFE_FAILURES.contains(supplied)?supplied:"GIT_PREPARATION_FAILED";
        };
        return unknown ? "GIT_OUTCOME_UNKNOWN" : mapped;
    }

    @Override
    public Map<String,Object> dispatch(TaskContextRecord context,long epoch,Instant deadline) {
        store.markPreparing(context.runId());
        var revision = store.revision(context.runId(), context.run().get("current_revision"));
        Map<String,Object> input=new LinkedHashMap<>();
        input.put("workType",context.run().get("work_type")); input.put("requirementRevision",context.run().get("current_revision"));
        input.put("requirementName",revision.get("title")); if(revision.get("description")!=null) input.put("requirementDescription",revision.get("description"));
        input.put("workflowVersion",context.run().get("workflow_version")); input.put("upstreamArtifacts",List.of());
        input.put("projectId",context.run().get("project_id")); input.put("requirementId",context.run().get("requirement_id"));
        input.put("gitPlan",GitPlanPolicy.projection(context.run())); input.put("gitOperations",dispatchOperations(context));
        if(context.run().get("github_namespace")!=null) input.put("githubNamespace",context.run().get("github_namespace"));
        if(context.run().get("repository_id")!=null) {
            Map<String,Object> repo=new LinkedHashMap<>(); repo.put("provider",context.run().get("repository_provider"));
            repo.put("repositoryId",context.run().get("provider_repository_id")); repo.put("displayName",context.run().get("repository_name"));
            if(context.run().get("repository_default_branch")!=null) repo.put("defaultBranch",context.run().get("repository_default_branch"));
            input.put("repository",repo);
        }
        Map<String,Object> job=new LinkedHashMap<>();
        job.put("taskId",context.task()); job.put("attemptId",context.attempt().get("attempt_id")); job.put("epoch",epoch);
        job.put("runId",context.runId()); job.put("kind","git"); job.put("deadlineAt",deadline.toString()); job.put("input",input);
        if(context.attempt().get("checkpoint")!=null) {
            try { job.put("checkpoint",mapper.readTree(context.attempt().get("checkpoint").toString())); }
            catch(com.fasterxml.jackson.core.JsonProcessingException invalid) { throw new IllegalStateException(invalid); }
        }
        return job;
    }
}
