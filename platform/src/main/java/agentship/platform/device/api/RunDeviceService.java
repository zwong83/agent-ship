package agentship.platform.device.api;

import agentship.platform.shared.model.record.ActorRecord;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;

public interface RunDeviceService {
    DeviceBindingRecord consumeProof(ActorRecord actor, JsonNode proof, String origin);
    Map<String, Object> status(UUID device);
}
