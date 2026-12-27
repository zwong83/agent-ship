package agentship.worker;

import java.util.Locale;

final class WorkerProcesses {
    private WorkerProcesses() {}

    /** Remove parent sessions and transport credentials, including mixed-case Windows keys. */
    static ProcessBuilder isolated(ProcessBuilder builder) {
        builder.environment().keySet().removeIf(raw -> {
            String key = raw.toUpperCase(Locale.ROOT);
            return key.startsWith("AGENTSHIP_") || key.startsWith("GIT_")
                    || (key.startsWith("CODEX_") && !key.equals("CODEX_HOME"))
                    || key.equals("SSH_AUTH_SOCK") || key.equals("GH_TOKEN") || key.equals("GITHUB_TOKEN");
        });
        return builder;
    }
}
