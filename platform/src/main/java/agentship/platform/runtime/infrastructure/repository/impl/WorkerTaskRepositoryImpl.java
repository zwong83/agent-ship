package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.device.api.WorkerDeviceRepository;
import agentship.platform.runtime.domain.repository.RunLockRepository;
import agentship.platform.runtime.domain.repository.WorkerTaskRepository;
import agentship.platform.runtime.infrastructure.mapper.WorkerTaskMapper;
import agentship.platform.runtime.model.record.TaskContextRecord;
import agentship.platform.runtime.model.record.WorkerTaskCandidateRecord;
import agentship.platform.web.exception.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class WorkerTaskRepositoryImpl implements WorkerTaskRepository {
    private final WorkerTaskMapper statements;
    private final RunLockRepository runs;
    private final WorkerDeviceRepository devices;

    WorkerTaskRepositoryImpl(WorkerTaskMapper statements, RunLockRepository runs, WorkerDeviceRepository devices) {
        this.statements = statements;
        this.runs = runs;
        this.devices = devices;
    }

    @Override
    public TaskContextRecord lock(UUID device, UUID task, boolean skip) {
        var ids=statements.taskIds(task, device);
        if(ids.isEmpty()) throw new ApiException(404,"NOT_FOUND","The task does not exist or does not belong to the current computer");
        var identity=ids.getFirst();
        var run=runs.lock((UUID) identity.get("run_id"), (UUID) identity.get("requirement_id"), skip);
        if(run==null) return null;
        var attempt=statements.lockAttempt(task);
        devices.requireActive(device, !skip);
        return new TaskContextRecord(task, run, attempt);
    }

    @Override
    public void attention(TaskContextRecord context, String code) {
        statements.flagAttempt(Map.of("code",code,"task",context.task(),"attempt",context.attempt().get("attempt_number")));
        statements.flagRun(context.runId(), code);
    }

    @Override
    public List<WorkerTaskCandidateRecord> candidates(UUID device, boolean agents) {
        return statements.candidates(device, agents);
    }

    @Override
    public WorkerTaskCandidateRecord renewal(UUID device, UUID task, boolean agents) {
        var rows = statements.renewal(task, device, agents);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    @Override
    public long nextEpoch() {
        return statements.nextEpoch();
    }

    @Override
    public void renew(TaskContextRecord task, Instant deadline) {
        statements.renew(Map.of("deadline", Timestamp.from(deadline), "task", task.task(), "attempt", task.attempt().get("attempt_number")));
    }

    @Override
    public void lease(TaskContextRecord task, long epoch, Instant deadline) {
        statements.lease(Map.of("epoch", epoch, "deadline", Timestamp.from(deadline), "task", task.task(),
                "attempt", task.attempt().get("attempt_number")));
    }

    @Override
    public void recordEvent(TaskContextRecord task, UUID receipt, long sequence, String type, String key) {
        statements.recordEvent(Map.of("id", receipt, "task", task.task(), "attempt", task.attempt().get("attempt_number"),
                "epoch", task.epoch(), "sequence", sequence, "type", type, "key", key));
    }

    @Override
    public void saveGitProgress(TaskContextRecord task, String checkpoint) {
        statements.saveGitProgress(Map.of("checkpoint", checkpoint, "task", task.task(), "attempt", task.attempt().get("attempt_number")));
    }

    @Override
    public void succeed(TaskContextRecord task) {
        statements.succeed(Map.of("task", task.task(), "attempt", task.attempt().get("attempt_number")));
    }

    @Override
    public void eventAccepted(TaskContextRecord task, long sequence) {
        statements.eventAccepted(Map.of("sequence", sequence, "task", task.task(), "attempt", task.attempt().get("attempt_number")));
    }
}
