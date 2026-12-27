package agentship.platform.device.api;

import java.util.UUID;

public interface WorkerDeviceRepository {
    WorkerDeviceRecord authenticate(String authorization);
    void requireActive(UUID device, boolean lockForShare);
    void heartbeat(UUID device, String codexStatus);
}
