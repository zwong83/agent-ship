package agentship.platform.runtime.application.service;

import agentship.platform.device.api.WorkerDeviceRecord;
import agentship.platform.runtime.domain.model.SchedulingNodeRecord;
import java.util.List;
import java.util.Map;

public interface NodeSchedulingService {
    void initialize(WorkerDeviceRecord device);

    void advance(Map<String, Object> run);

    List<SchedulingNodeRecord> nodes(Map<String, Object> run);
}
