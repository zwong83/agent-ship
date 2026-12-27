package agentship.worker;

import agentship.protocol.device.DeviceProofCodec;
import java.net.URI;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

record WorkerSettingsRecord(String origin, Path directory, String pairCode, int port, String name, String mode,
        boolean executeGit, boolean executeAgents, String provider) {
    static WorkerSettingsRecord parse(String[] arguments) {
        Map<String,String> values = new HashMap<>();
        for (int i=0;i<arguments.length;i++) {
            if (arguments[i].equals("--worker")) continue;
            if (List.of("--execute-git", "--execute-agents").contains(arguments[i])) {
                if (values.put(arguments[i], "true") != null) throw new IllegalArgumentException();
                continue;
            }
            String key = arguments[i];
            if (!List.of("--platform","--state-dir","--pair-code","--port","--name","--mode","--git-provider").contains(key)
                    || i+1 >= arguments.length || values.put(key,arguments[++i]) != null) throw new IllegalArgumentException();
        }
        String origin = DeviceProofCodec.normalizeOrigin(values.getOrDefault("--platform","http://127.0.0.1:4173"));
        URI uri = URI.create(origin);
        if ("http".equals(uri.getScheme()) && !List.of("127.0.0.1","localhost","[::1]").contains(uri.getHost()))
            throw new IllegalArgumentException("Platform origins outside loopback require HTTPS");
        if (!values.containsKey("--state-dir")) throw new IllegalArgumentException("An explicit state directory is required");
        int port = Integer.parseInt(values.getOrDefault("--port","4781"));
        String mode = values.getOrDefault("--mode","demo"), name = values.getOrDefault("--name","My computer");
        if (port < 1024 || port > 65535 || name.isBlank() || name.length() > 120 || !List.of("demo","codex","local").contains(mode)) throw new IllegalArgumentException();
        boolean executeGit=values.containsKey("--execute-git");
        boolean executeAgents=values.containsKey("--execute-agents");
        if (executeAgents && !executeGit) throw new IllegalArgumentException();
        String provider=values.getOrDefault("--git-provider",mode.equals("codex")?"github":mode);
        if (mode.equals("codex") && provider.equals("local")) mode = "local";
        if (!provider.equals(mode.equals("codex") ? "github" : mode)) throw new IllegalArgumentException();
        if (executeGit && provider.equals("github") && System.getenv().getOrDefault("AGENTSHIP_GITHUB_TOKEN","").isBlank())
            throw new IllegalArgumentException("GitHub token required");
        return new WorkerSettingsRecord(origin,Path.of(values.get("--state-dir")).toAbsolutePath().normalize(),values.get("--pair-code"),port,name,mode,executeGit,executeAgents,provider);
    }
}
