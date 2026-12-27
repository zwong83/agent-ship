package agentship.platform.runtime.domain.policy;

import agentship.platform.runtime.domain.model.PlannedGitOperationRecord;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Deterministic scopes shared by startup grants, dispatch and evidence validation. */
public final class GitPlanPolicy {
    private GitPlanPolicy() {}

    public static String provider(String mode) {
        return switch (mode) {
            case "codex" -> "github";
            case "local", "demo" -> mode;
            default -> throw new IllegalArgumentException("Unsupported worker mode");
        };
    }

    public static String repositoryKey(String mode, Object requirement, Object device) {
        String prefix = "git:" + mode + ":";
        if (!"codex".equals(mode)) prefix += "device:" + device + ":";
        return prefix + "requirement:" + requirement + ":repository";
    }

    private static boolean create(Map<String,Object> run) {
        return run.get("github_namespace") != null || "local".equals(run.get("mode"));
    }

    public static String repository(Map<String,Object> run) {
        if (!create(run)) return (String)run.get("repository_name");
        String namespace = "local".equals(run.get("mode")) ? "local" : (String)run.get("github_namespace");
        return namespace + "/agentship-" + run.get("requirement_id");
    }

    public static String workBranch(Map<String,Object> run) { return run.get("work_type")+"/"+run.get("id"); }
    public static List<PlannedGitOperationRecord> operations(Map<String,Object> run) {
        String repo=repository(run), prefix="git:"+run.get("mode")+":";
        List<PlannedGitOperationRecord> operations=new ArrayList<>();
        if (create(run)) {
            String key = (String)run.get("repository_operation_key");
            if (key == null) key = repositoryKey((String)run.get("mode"), run.get("requirement_id"), run.get("device_id"));
            operations.add(new PlannedGitOperationRecord(key,"create_repository",repo));
        }
        if(!"hotfix".equals(run.get("work_type"))) operations.add(new PlannedGitOperationRecord(prefix+"run:"+run.get("id")+":base","create_base_branch",repo+"#refs/heads/dev"));
        operations.add(new PlannedGitOperationRecord(prefix+"run:"+run.get("id")+":work","create_work_branch",repo+"#refs/heads/"+workBranch(run)));
        return operations;
    }
    public static Map<String,Object> projection(Map<String,Object> run) {
        boolean create=create(run), hotfix="hotfix".equals(run.get("work_type"));
        boolean github="codex".equals(run.get("mode"));
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("provider",github?"github":"local"); value.put("repositoryName",repository(run)); value.put("createRepository",create);
        value.put("defaultBranch",run.get("git_default_branch")); value.put("baseSource",hotfix?"repository_default":"dev");
        value.put("baseBranch",hotfix?run.get("git_default_branch"):"dev"); value.put("ensureDev",!hotfix);
        value.put("workBranch",workBranch(run)); value.put("visibility",create&&github?"private":null);
        return value;
    }
}
