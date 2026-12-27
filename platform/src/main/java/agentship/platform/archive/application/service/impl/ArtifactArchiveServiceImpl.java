package agentship.platform.archive.application.service.impl;

import agentship.platform.archive.application.service.ArtifactArchiveService;
import agentship.platform.archive.domain.repository.ArchiveRepository;
import agentship.platform.archive.model.record.ArchiveEntryRecord;
import agentship.platform.archive.model.record.OwnedArchiveRecord;
import agentship.platform.device.api.WorkerDeviceRepository;
import agentship.platform.identity.api.BrowserSessionRepository;
import agentship.platform.runtime.api.ArchiveRunRecord;
import agentship.platform.runtime.api.ArchiveRunRepository;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.RequestFields;
import agentship.platform.web.exception.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Each approval fixes one coordinator snapshot and one create-only tag. */
@Service
public class ArtifactArchiveServiceImpl implements ArtifactArchiveService {
    private static final Set<String> RETRYABLE_FAILURES = Set.of(
            "ARCHIVE_SOURCE_UNAVAILABLE", "ARCHIVE_TARGET_UNAVAILABLE", "ARCHIVE_GRANT_REQUIRED");
    private static final Set<String> FAILED_REASONS = Set.of("ARCHIVE_SOURCE_UNAVAILABLE", "ARCHIVE_PRIVATE_FILE",
            "ARCHIVE_TAG_CONFLICT", "ARCHIVE_TARGET_UNAVAILABLE", "ARCHIVE_GRANT_REQUIRED");
    private final ArchiveRepository store;
    private final ArchiveRunRepository runs;
    private final WorkerDeviceRepository devices;
    private final BrowserSessionRepository sessions;

    ArtifactArchiveServiceImpl(ArchiveRepository store, ArchiveRunRepository runs, WorkerDeviceRepository devices, BrowserSessionRepository sessions) {
        this.store = store;
        this.runs = runs;
        this.devices = devices;
        this.sessions = sessions;
    }

    @Override
    @Transactional
    public Map<String, Object> approve(ActorRecord actor, UUID runId, JsonNode body, String requestId) {
        UUID artifact = RequestFields.id(body, "artifactId");
        String expected = sha(body, "expectedCommit");
        Instant retryAt = body.has("retryApprovalAt") ? RequestFields.instant(body, "retryApprovalAt") : null;
        if (!body.path("publicApproved").isBoolean() || !body.path("publicApproved").booleanValue()) throw ApiException.invalid();
        var run = lockRun(runId);
        sessions.requireActive(actor.id(), actor.sessionId());
        if (!actor.id().equals(run.currentOwner()) || !actor.id().equals(run.initiator())) throw missing();
        if (!"completed".equals(run.state())) throw RequestFields.conflict("ARCHIVE_NOT_READY", "The delivered product can be archived after the process is completed.");
        if (!runs.matchesFinalArtifact(runId, artifact, expected)) {
            throw RequestFields.conflict("ARCHIVE_CANDIDATE_CHANGED", "Please select the product of the currently completed node.");
        }
        if (store.approve(artifact, runId, run.deviceId(), actor.id(), retryAt)) {
            store.auditApproval(artifact, runId, actor.id(), requestId);
            runs.archiveChanged(runId);
        }
        return view(store.read(artifact));
    }

    @Override
    @Transactional
    public Map<String, Object> poll(String authorization) {
        var device = devices.authenticate(authorization);
        for (var candidate : store.candidates(device.id())) {
            var run = runs.tryLockArchiveRun(candidate.run(), candidate.requirement());
            if (run == null) continue;
            var source = store.lockSource(candidate.artifact(), device.id());
            if (source == null) continue;
            var entry = source.archive();
            devices.requireActive(device.id(), true);
            if (entry.exportCommit() == null && !grantCurrent(run, entry)) {
                store.failed(candidate.artifact(), "ARCHIVE_GRANT_REQUIRED");
                continue;
            }
            var lease = store.lease(candidate.artifact());
            Map<String, Object> job = new LinkedHashMap<>();
            job.put("artifactId", candidate.artifact());
            job.put("runId", candidate.run());
            job.put("epoch", lease.epoch());
            job.put("deadlineAt", lease.deadline().toString());
            job.put("approvedAt", entry.approvedAt().toString());
            job.put("mode", run.mode());
            job.put("repositoryName", run.repositoryName());
            job.put("repositoryId", run.repositoryId());
            job.put("requirementId", run.requirementId());
            job.put("baseCommit", run.baseCommit());
            job.put("sourceCommit", source.commit());
            job.put("sourceRef", source.ref());
            job.put("contentDigest", "sha256:" + HexFormat.of().formatHex(source.digest()));
            job.put("ref", tag(entry));
            if (entry.exportCommit() != null) job.put("exportCommit", entry.exportCommit());
            return Map.of("job", job);
        }
        return Map.of();
    }

    @Override
    @Transactional
    public Map<String, Object> authorize(String authorization, JsonNode body) {
        var job = owned(authorization, body);
        var entry = job.entry();
        fence(entry, body);
        String export = sha(body, "exportCommit");
        if (entry.exportCommit() != null) {
            if (!export.equals(entry.exportCommit())) throw RequestFields.conflict("ARCHIVE_CANDIDATE_CHANGED", "Archive snapshot is pinned.");
            return Map.of("decision", "reconcile");
        }
        if (!grantCurrent(job.run(), entry)) {
            throw new ApiException(403, "ARCHIVE_GRANT_REQUIRED", "The archiving authorization has expired or the person responsible has changed.");
        }
        Instant limit = Instant.now().plusSeconds(25);
        Instant grantLimit = entry.approvedAt().plusSeconds(86_400);
        if (grantLimit.isBefore(limit)) limit = grantLimit;
        if (entry.leaseUntil().isBefore(limit)) limit = entry.leaseUntil();
        if (!limit.isAfter(Instant.now())) throw stale();
        store.pinCommit(entry.artifact(), export);
        return Map.of("decision", "dispatch", "expiresAt", limit.toString());
    }

    @Override
    @Transactional
    public Map<String, Object> result(String authorization, JsonNode body) {
        var entry = owned(authorization, body).entry();
        String state = RequestFields.text(body, "state", 20);
        if (!Set.of("succeeded", "failed", "unknown").contains(state)) throw ApiException.invalid();
        if ("succeeded".equals(state)) {
            if (!sha(body, "observedCommit").equals(entry.exportCommit()) ||
                    !tag(entry).equals(RequestFields.text(body, "ref", 180))) {
                throw RequestFields.conflict("ARCHIVE_EVIDENCE_MISMATCH", "The archived evidence does not match a pinned tag or commit.");
            }
            if ("succeeded".equals(entry.state())) return Map.of("accepted", true, "duplicate", true);
        }
        fence(entry, body);
        if ("failed".equals(state)) {
            String reason = RequestFields.text(body, "reasonCode", 80);
            store.failed(entry.artifact(), FAILED_REASONS.contains(reason) ? reason : "ARCHIVE_TARGET_UNAVAILABLE");
        } else if ("unknown".equals(state)) {
            store.unknown(entry.artifact());
        } else {
            store.succeeded(entry.artifact());
        }
        runs.archiveChanged(entry.run());
        return Map.of("accepted", true);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<UUID, Map<String, Object>> views(UUID run, Set<UUID> visibleArtifacts) {
        Map<UUID, Map<String, Object>> views = new LinkedHashMap<>();
        for (var entry : store.readVisible(run, visibleArtifacts)) {
            views.put(entry.artifact(), view(entry));
        }
        return views;
    }

    private OwnedArchiveRecord owned(String authorization, JsonNode body) {
        var device = devices.authenticate(authorization);
        UUID artifact = RequestFields.id(body, "artifactId");
        UUID runId = store.ownedRun(artifact, device.id());
        if (runId == null) throw missing();
        var run = lockRun(runId);
        var entry = store.lockOwned(artifact, device.id());
        devices.requireActive(device.id(), true);
        return new OwnedArchiveRecord(run, entry);
    }

    private static void fence(ArchiveEntryRecord entry, JsonNode body) {
        long epoch = RequestFields.number(body, "epoch", 1, Long.MAX_VALUE);
        if (!"leased".equals(entry.state()) || entry.epoch() != epoch || !entry.leaseUntil().isAfter(Instant.now())) {
            throw stale();
        }
    }

    private static boolean grantCurrent(ArchiveRunRecord run, ArchiveEntryRecord entry) {
        return "completed".equals(run.state()) && entry.approvedBy().equals(run.currentOwner()) &&
                entry.approvedAt().plusSeconds(86_400).isAfter(Instant.now());
    }

    private ArchiveRunRecord lockRun(UUID runId) {
        var run = runs.lockArchiveRun(runId);
        if (run == null) throw missing();
        return run;
    }

    private static Map<String, Object> view(ArchiveEntryRecord entry) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("state", entry.state());
        view.put("ref", tag(entry));
        if ("succeeded".equals(entry.state())) view.put("commit", entry.exportCommit());
        if (entry.reasonCode() != null) view.put("reasonCode", entry.reasonCode());
        if ("failed".equals(entry.state()) && entry.exportCommit() == null
                && entry.reasonCode() != null && RETRYABLE_FAILURES.contains(entry.reasonCode())) {
            view.put("retryable", true);
            view.put("retryApprovalAt", entry.approvedAt().toString());
        }
        return view;
    }

    private static String tag(ArchiveEntryRecord entry) {
        return "refs/tags/agentship/" + entry.run() + "/" + entry.artifact();
    }

    private static String sha(JsonNode body, String field) {
        String sha = RequestFields.text(body, field, 64);
        if (!sha.matches("[0-9a-f]{40}|[0-9a-f]{64}")) throw ApiException.invalid();
        return sha;
    }

    private static ApiException missing() { return new ApiException(404, "NOT_FOUND", "The archive task does not exist or does not have access rights."); }
    private static ApiException stale() { return RequestFields.conflict("ARCHIVE_LEASE_LOST", "The archive task lease has expired."); }
}
