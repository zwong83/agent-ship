package agentship.platform.device.application.service;

import agentship.platform.device.api.DeviceBindingRecord;
import agentship.platform.device.api.RunDeviceService;
import agentship.platform.shared.model.record.ActorRecord;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;

public interface DeviceService extends RunDeviceService {
    Map<String,Object> pairing(ActorRecord actor, String origin, String requestId);

    Map<String,Object> challenge(ActorRecord actor, String origin);

    Map<String,Object> devices(ActorRecord actor);

    Map<String,Object> status(UUID id);

    Map<String,Object> pair(JsonNode body, String origin, String requestId);

    DeviceBindingRecord consumeProof(ActorRecord actor, JsonNode proof, String origin);
}
