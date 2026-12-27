package agentship.platform.runtime.application.service;

import agentship.platform.runtime.model.record.GitObservationRecord;
import agentship.platform.runtime.model.record.GitOperationRecord;
import agentship.platform.runtime.model.record.TaskContextRecord;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface GitOperationService {
    List<GitOperationRecord> ensure(TaskContextRecord context);

    List<Map<String,Object>> dispatchOperations(TaskContextRecord context);

    Map<String,Object> authorize(TaskContextRecord context,JsonNode body);

    GitObservationRecord observation(TaskContextRecord context,JsonNode evidence);

    void complete(TaskContextRecord context,JsonNode evidence);

    UUID operationId(String key);

    String failureReason(TaskContextRecord context,JsonNode result);

    Map<String,Object> dispatch(TaskContextRecord context,long epoch,Instant deadline);
}
