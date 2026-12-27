package agentship.platform.identity.infrastructure.mapper;

import agentship.platform.identity.application.command.CreateAccountCommand;
import agentship.platform.identity.application.port.IdentityRepository;
import agentship.platform.identity.model.record.BrowserSessionRecord;
import agentship.platform.identity.model.record.ContactRecord;
import agentship.platform.identity.model.record.DeactivationRecord;
import agentship.platform.identity.model.record.LoginCredentialRecord;
import agentship.platform.identity.model.record.SessionDeviceRecord;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface IdentityMapper extends IdentityRepository {
    @Override
    boolean emailTaken(@Param("email") String email);

    @Override
    Optional<UUID> lockRecoveryAccount(@Param("email") String email, @Param("purpose") String purpose);

    @Override
    int storeProof(@Param("email") String email, @Param("purpose") String purpose, @Param("digest") byte[] digest);

    @Override
    int consumeProof(@Param("email") String email, @Param("purpose") String purpose, @Param("digest") byte[] digest);

    @Override
    int register(CreateAccountCommand account);

    @Override
    Optional<DeactivationRecord> lockDeactivation(@Param("accountId") UUID accountId, @Param("sessionId") UUID sessionId);

    @Override
    Optional<OffsetDateTime> deactivateAccount(@Param("accountId") UUID accountId, @Param("sessionId") UUID sessionId);

    @Override
    int restoreAccount(@Param("accountId") UUID accountId);

    @Override
    int clearProofs(@Param("email") String email);

    @Override
    int changePassword(@Param("accountId") UUID accountId, @Param("hash") String hash);

    @Override
    Optional<LoginCredentialRecord> credentials(@Param("emailLogin") boolean emailLogin, @Param("loginKey") String loginKey);

    @Override
    List<SessionDeviceRecord> activeDevices(@Param("accountId") UUID accountId);

    @Override
    int createSession(@Param("sessionId") UUID sessionId, @Param("accountId") UUID accountId, @Param("digest") byte[] digest, @Param("label") String label);

    @Override
    int touchSession(@Param("sessionId") UUID sessionId);

    @Override
    Optional<BrowserSessionRecord> authenticate(@Param("digest") byte[] digest);

    @Override
    Optional<ContactRecord> contact(@Param("accountId") UUID accountId, @Param("sessionId") UUID sessionId);

    @Override
    int revokeSession(@Param("sessionId") UUID sessionId, @Param("accountId") UUID accountId);

    @Override
    int releaseLeases(@Param("sessionId") UUID sessionId);

    @Override
    int cleanExpired();

    @Override
    int cleanProofs();

    @Override
    int createProject(@Param("projectId") UUID projectId, @Param("name") String name);

    @Override
    int grantPermissions(@Param("projectId") UUID projectId, @Param("accountId") UUID accountId);

    @Override
    int audit(@Param("eventId") UUID eventId, @Param("requestId") String requestId, @Param("actor") UUID actor,
            @Param("accountId") UUID accountId, @Param("action") String action);
}
