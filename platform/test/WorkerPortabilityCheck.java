package agentship.worker;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;

/** Run from a private scratch parent, with Jackson on the classpath. No account is used. */
public class WorkerPortabilityCheck {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static String id() { return UUID.randomUUID().toString(); }
    private static void require(boolean success, String reason) {
        if (!success) throw new AssertionError(reason);
    }

    private static void checkPrivate(Path state) throws Exception {
        WorkerFiles.requirePrivate(state, true);
        Path file = WorkerFiles.temporary(state, "credentials-");
        var acl = Files.getFileAttributeView(file, java.nio.file.attribute.AclFileAttributeView.class);
        if (acl == null) {
            Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
        } else {
            var entries = acl.getAcl();
            var users = file.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName("BUILTIN\\Users");
            entries.add(java.nio.file.attribute.AclEntry.newBuilder().setType(java.nio.file.attribute.AclEntryType.ALLOW)
                    .setPrincipal(users).setPermissions(java.nio.file.attribute.AclEntryPermission.READ_DATA).build());
            acl.setAcl(entries);
        }
        try {
            WorkerFiles.requirePrivate(file, false);
            throw new AssertionError("Worker accepted a shared credential file");
        } catch (java.io.IOException expected) {
            System.out.println("PASS shared credential file rejected");
        }
    }

    private static void longPaths(Path state) throws Exception {
        Path jobs = AgentWorkspace.directory(state, "agent-jobs");
        var provider = new LocalGitProvider(state);
        String requirement = id(), name = "owner/agentship-" + requirement, run = id();
        provider.createRepository(name, requirement, () -> {});
        var repo = provider.findRepository(name, requirement, true);
        var input = JSON.createObjectNode();
        var git = input.putObject("git");
        git.set("repository", JSON.valueToTree(repo.view()));
        git.put("baseCommit", provider.reference(repo, "main"));
        git.put("workBranch", "feature/" + run);
        var first = new AgentWorkspace(jobs, run, id(), id(), input, provider, () -> {});
        first.prepare(true, true);
        Path relative = Path.of("output", "checks", "nested".repeat(25), "task.md");
        Files.createDirectories(first.path().resolve(relative).getParent());
        Files.writeString(first.path().resolve(relative), "worker test");
        var result = first.archive("worker report", true, true);
        input.putArray("upstreamArtifacts").add(JSON.valueToTree(result));
        var second = new AgentWorkspace(jobs, run, id(), id(), input, provider, () -> {});
        second.prepare(true, true);
        require(Files.readString(second.path().resolve(relative)).equals("worker test"), "Long file lost");
        require(second.context().contains("worker report"), "Missing upstream report");
        System.out.println("PASS real Git checkout, long paths and handoff");
    }

    private static void command(Path state) throws Exception {
        var builder = CodexAppServer.command(state);
        var env = builder.environment();
        require(!env.containsKey("AGENTSHIP_GITHUB_TOKEN") && !env.containsKey("GIT_SSH_COMMAND")
                && !env.containsKey("CODEX_SHELL_TEST"), "Codex inherited worker inputs");
        require(builder.command().contains("shell_environment_policy.inherit=none"), "Missing shell isolation");
        if (java.io.File.separatorChar == '\\') {
            for (String name : java.util.List.of("SystemRoot", "PATH", "USERPROFILE", "TEMP", "LOCALAPPDATA")) {
                require(builder.command().stream().anyMatch(s -> s.startsWith("shell_environment_policy.set." + name + "=")),
                        "Missing Windows process prerequisite " + name);
            }
        }
        if (java.io.File.separatorChar == '\\') {
            // Windows can strip nested quotes and split a PATH containing spaces.
            var args = new java.util.ArrayList<>(java.util.List.of(
                    System.getProperty("java.home") + "/bin/java.exe", "-cp", System.getProperty("java.class.path"),
                    WorkerPortabilityCheck.class.getName(), "--check-argv"));
            args.addAll(builder.command().subList(1, builder.command().size()));
            var child = builder.command(args).inheritIO().start();
            try {
                require(child.waitFor(8, java.util.concurrent.TimeUnit.SECONDS) && child.exitValue() == 0,
                        "Windows child argv lost a required value");
            } finally {
                if (child.isAlive()) child.destroyForcibly();
            }
        }
        System.out.println("PASS Codex process environment and Windows shell prerequisites");
    }

    private static void githubPrivacy() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        var post = new java.util.concurrent.atomic.AtomicReference<com.fasterxml.jackson.databind.JsonNode>();
        String requirement = id(), name = "fixture/test";
        var repo = JSON.createObjectNode().put("id", 42).put("full_name", name).put("default_branch","main")
                .put("description","AgentShip requirement " + requirement).put("private",true);
        server.createContext("/", exchange -> {
            try (exchange) {
                if (exchange.getRequestMethod().equals("POST")) post.set(JSON.readTree(exchange.getRequestBody()));
                byte[] bytes = JSON.writeValueAsBytes(exchange.getRequestURI().getPath().equals("/user")
                        ? java.util.Map.of("login", "fixture") : repo);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            System.setProperty("agentship.test.allow-fake-github","true");
            System.setProperty("agentship.test.github-api","http://127.0.0.1:" + server.getAddress().getPort());
            var provider = new GitHubProvider("synthetic");
            provider.createRepository(name, requirement, () -> {});
            require(post.get().path("private").asBoolean(false), "GitHub creation must be private");
            require(provider.findRepository(name, requirement, true).repositoryId().equals("42"), "Private readback");
            repo.put("private",false);
            try {
                provider.findRepository(name, requirement, true);
                throw new AssertionError("Accepted public repository readback");
            } catch (GitProvider.ProviderException expected) {
                require(expected.code.equals("REPOSITORY_CONFLICT"), "Wrong public repo failure");
            }
            System.out.println("PASS private GitHub creation and visibility verification");
        } finally {
            server.stop(0);
            System.clearProperty("agentship.test.allow-fake-github");
            System.clearProperty("agentship.test.github-api");
        }
    }

    private static void workspaceError(Path state, String expected) throws Exception {
        var outcome = new java.util.concurrent.CompletableFuture<String>();
        var local = new LocalGitProvider(state);
        try (var worker = new AgentWorker(state, local, (path, body, key) -> {
            var event = JSON.valueToTree(body);
            outcome.complete(event.path("result").path("reasonCode").asText());
            return JSON.createObjectNode();
        }, true)) {
            var response = JSON.createObjectNode();
            var job = response.putArray("jobs").addObject().put("kind", "coordinator").put("taskId", id())
                    .put("runId", id()).put("attemptId", id()).put("epoch", 1).put("wave", 1)
                    .put("deadlineAt", java.time.Instant.now().plusSeconds(30).toString());
            var git = job.putObject("input").putObject("git").put("baseCommit","a".repeat(40)).put("workBranch","feature/a");
            git.putObject("repository").put("provider","demo").put("displayName", "fixture/missing");
            worker.receive(response);
            String code = outcome.get(15, java.util.concurrent.TimeUnit.SECONDS);
            require(code.equals(expected), "Expected " + expected + ", got " + code);
            long deadline = System.nanoTime() + java.time.Duration.ofSeconds(5).toNanos();
            while (!worker.activeLeases().isEmpty() && System.nanoTime() < deadline) Thread.sleep(25);
            require(worker.activeLeases().isEmpty(), "Worker did not finish its journal");
        }
        System.out.println("PASS " + expected);
    }

    public static void main(String[] args) throws Exception {
        if (args[0].equals("--check-argv")) {
            for (String key : java.util.List.of("PATH", "USERPROFILE", "LOCALAPPDATA")) {
                String value = System.getenv(key);
                String quote = value.contains("'") ? "'".repeat(3) : "'";
                require(java.util.List.of(args).contains("shell_environment_policy.set." + key + "=" + quote + value + quote),
                        "Shell override did not preserve " + key);
            }
            return;
        }
        Path root = Files.createTempDirectory(Path.of(args[0]), "worker ");
        try {
            Path state = AgentWorkspace.directory(root, "native");
            try (var git = new GitWorker(state, new LocalGitProvider(state), (p,b,k) -> null)) {
                require(git.availableSlots() == 1, "Git worker unavailable");
            }
            System.out.println("PASS native directories and worker startup");
            workspaceError(state, "AGENT_WORKSPACE_FAILED");
            if (java.io.File.separatorChar == '\\') {
                workspaceError(AgentWorkspace.directory(state, "long state path".repeat(4)), "AGENT_PATH_TOO_LONG");
            }
            githubPrivacy();
            command(state);
            checkPrivate(state); longPaths(state);
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    path.toFile().setWritable(true);
                    Files.delete(path);
                }
            }
        }
    }
}
