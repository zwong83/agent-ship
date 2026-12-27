package agentship.platform.runtime.application.port;

import agentship.platform.runtime.model.record.AttemptArtifactRecord;
import agentship.platform.runtime.model.record.OperatorActionRecord;
import agentship.platform.runtime.model.record.RunAttemptRecord;
import java.util.List;
import java.util.Map;

public interface RunAttemptHistoryRepository {
    List<RunAttemptRecord> attempts(Map<String, ?> params);

    List<OperatorActionRecord> operatorActions(Map<String, ?> params);

    List<AttemptArtifactRecord> artifacts(Map<String, ?> params);

    List<AttemptArtifactRecord> artifact(Map<String, ?> params);

    Boolean activeSession(Map<String, ?> params);

    Boolean visibleRun(Map<String, ?> params);
}
