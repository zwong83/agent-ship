import agentship.platform.runtime.domain.policy.GitPlanPolicy;
import agentship.platform.runtime.application.query.AgentRunStatus;
import agentship.platform.runtime.application.query.GitStatusMessages;
import java.util.HashMap;
import java.util.Map;

public final class GitPlanCheck {
    private static Map<String,Object> run(String mode,String device) {
        Map<String,Object> row = new HashMap<>(Map.of("id", "run", "device_id", device,
                "requirement_id", "request", "mode", mode, "work_type", "feature"));
        if (!mode.equals("local")) row.put("github_namespace","owner");
        return row;
    }
    private static void check(boolean passed,String label) {
        if(!passed) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        var local = run("local","device1");
        var plan = GitPlanPolicy.projection(local);
        check("local".equals(plan.get("provider")), "real local Git plan must not target GitHub");
        check("local/agentship-request".equals(GitPlanPolicy.repository(local)), "stable namespace-free repository");
        check(Boolean.TRUE.equals(plan.get("createRepository")) && plan.get("visibility")==null, "no public visibility");
        for (String mode : new String[]{"local","demo"}) {
            var first = GitPlanPolicy.operations(run(mode,"device1"));
            var second = GitPlanPolicy.operations(run(mode,"device2"));
            check(first.size()==3 && first.getFirst().effect().equals("create_repository"), "all new Git steps present");
            check(!first.getFirst().operationKey().equals(second.getFirst().operationKey()), "local repository intents fenced by device");
        }
        var github = run("codex","device1");
        check("private".equals(GitPlanPolicy.projection(github).get("visibility")), "new GitHub repositories private");
        check(GitPlanPolicy.operations(github).equals(GitPlanPolicy.operations(run("codex","device2"))), "GitHub intent independent of device");
        github.remove("github_namespace");
        github.put("repository_name","owner/existing");
        check(!Boolean.TRUE.equals(GitPlanPolicy.projection(github).get("createRepository")), "linked repository unchanged");
        check(GitPlanPolicy.projection(github).get("visibility")==null, "existing visibility unknown");
        check(GitStatusMessages.message("GIT_OPERATION_FAILED").contains("Git"), "actionable Git failure");
        for (String reason : new String[]{"AGENT_WORKSPACE_FAILED","AGENT_PATH_TOO_LONG","CODEX_START_FAILED"})
            check(AgentRunStatus.message(reason)!=null,"missing operator guidance for "+reason);
        System.out.println("PASS local scope, private GitHub plans and operator diagnostics");
    }
}
