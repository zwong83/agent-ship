package agentship.platform.runtime.domain.repository;

import agentship.platform.runtime.model.record.TaskContextRecord;
import agentship.platform.runtime.model.record.WorkerTaskCandidateRecord;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface WorkerTaskRepository {
    List<WorkerTaskCandidateRecord> candidates(UUID device, boolean agents);
    WorkerTaskCandidateRecord renewal(UUID device, UUID task, boolean agents);
    long nextEpoch();
    void renew(TaskContextRecord task, Instant deadline);
    void lease(TaskContextRecord task, long epoch, Instant deadline);
    void recordEvent(TaskContextRecord task, UUID receipt, long sequence, String type, String key);
    void saveGitProgress(TaskContextRecord task, String checkpoint);
    void succeed(TaskContextRecord task);
    void eventAccepted(TaskContextRecord task, long sequence);
    TaskContextRecord lock(UUID device, UUID task, boolean skipLocked);
    void attention(TaskContextRecord context, String code);
}
