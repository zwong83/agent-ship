package agentship.platform.device.infrastructure.mapper;

import agentship.platform.device.application.command.IssueChallengeCommand;
import agentship.platform.device.application.command.IssuePairingCommand;
import agentship.platform.device.application.command.RegisterDeviceCommand;
import agentship.platform.device.application.port.DeviceRepository;
import agentship.platform.device.model.record.DeviceChallengeRecord;
import agentship.platform.device.model.record.DeviceProofRecord;
import agentship.platform.device.model.record.DeviceStatusRecord;
import agentship.platform.device.model.record.PairingLookupRecord;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface DeviceMapper extends DeviceRepository {
    @Override
    int issuePairing(IssuePairingCommand input);

    @Override
    int issueChallenge(IssueChallengeCommand input);

    @Override
    List<UUID> devices(@Param("actor") UUID actor);

    @Override
    List<DeviceStatusRecord> status(@Param("id") UUID id);

    @Override
    List<PairingLookupRecord> lockPairing(@Param("digest") byte[] digest);

    @Override
    int insertDevice(RegisterDeviceCommand input);

    @Override
    int consumePairing(@Param("id") UUID id);

    @Override
    List<DeviceChallengeRecord> lockChallenge(@Param("id") UUID id, @Param("actor") UUID actor,
            @Param("session") UUID session, @Param("origin") String origin);

    @Override
    List<DeviceProofRecord> lockDevice(@Param("id") UUID id, @Param("actor") UUID actor,
            @Param("origin") String origin);

    @Override
    int consumeChallenge(@Param("id") UUID id);

    @Override
    void lockIssuance(@Param("scope") String scope);

    @Override
    Long countIssued(@Param("actor") UUID actor, @Param("pairing") boolean pairing);

    @Override
    List<UUID> session(@Param("actor") UUID actor, @Param("session") UUID session);

    @Override
    int audit(@Param("id") UUID id, @Param("request") String request, @Param("actor") UUID actor,
            @Param("target") UUID target, @Param("action") String action);
}
