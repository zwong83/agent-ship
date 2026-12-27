package agentship.platform.device.application.port;

import agentship.platform.device.application.command.IssueChallengeCommand;
import agentship.platform.device.application.command.IssuePairingCommand;
import agentship.platform.device.application.command.RegisterDeviceCommand;
import agentship.platform.device.model.record.DeviceChallengeRecord;
import agentship.platform.device.model.record.DeviceProofRecord;
import agentship.platform.device.model.record.DeviceStatusRecord;
import agentship.platform.device.model.record.PairingLookupRecord;
import java.util.List;
import java.util.UUID;

public interface DeviceRepository {
    int issuePairing(IssuePairingCommand input);

    int issueChallenge(IssueChallengeCommand input);

    List<UUID> devices(UUID actor);

    List<DeviceStatusRecord> status(UUID id);

    List<PairingLookupRecord> lockPairing(byte[] digest);

    int insertDevice(RegisterDeviceCommand input);

    int consumePairing(UUID id);

    List<DeviceChallengeRecord> lockChallenge(UUID id, UUID actor, UUID session, String origin);

    List<DeviceProofRecord> lockDevice(UUID id, UUID actor, String origin);

    int consumeChallenge(UUID id);

    void lockIssuance(String scope);

    Long countIssued(UUID actor, boolean pairing);

    List<UUID> session(UUID actor, UUID session);

    int audit(UUID id, String request, UUID actor, UUID target, String action);
}
