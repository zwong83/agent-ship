package agentship.platform.identity.infrastructure.mapper;

import agentship.platform.identity.application.command.CreateAccountCommand;
import agentship.platform.identity.application.port.IdentityRepository;
import agentship.platform.identity.model.record.BrowserSessionRecord;
import agentship.platform.identity.model.record.ContactRecord;
import agentship.platform.identity.model.record.LoginCredentialRecord;
import agentship.platform.identity.model.record.RegistrationStateRecord;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface IdentityMapper extends IdentityRepository {
    @Override
    int deleteExpiredIdentifiers(@Param("usernameKey") String usernameKey, @Param("emailKey") String emailKey,
            @Param("phone") String phone);

    @Override
    Optional<OffsetDateTime> register(CreateAccountCommand account);

    @Override
    int createRegistrationScope(@Param("accountId") UUID accountId, @Param("digest") byte[] digest);

    @Override
    List<UUID> lockRegistration(@Param("digest") byte[] digest);

    @Override
    Optional<RegistrationStateRecord> verify(@Param("channel") String channel,
            @Param("accountId") UUID accountId);

    @Override
    Optional<LoginCredentialRecord> credentials(@Param("emailLogin") boolean emailLogin, @Param("loginKey") String loginKey);

    @Override
    int createSession(@Param("sessionId") UUID sessionId, @Param("accountId") UUID accountId,
            @Param("digest") byte[] digest);

    @Override
    Optional<BrowserSessionRecord> authenticate(@Param("digest") byte[] digest);

    @Override
    Optional<ContactRecord> contact(@Param("accountId") UUID accountId,
            @Param("sessionId") UUID sessionId);

    @Override
    int revokeSession(@Param("sessionId") UUID sessionId, @Param("accountId") UUID accountId);

    @Override
    int releaseLeases(@Param("sessionId") UUID sessionId);

    @Override
    int cleanExpired();

    @Override
    Optional<RegistrationStateRecord> state(@Param("digest") byte[] digest);

    @Override
    int createProject(@Param("projectId") UUID projectId, @Param("name") String name);

    @Override
    int grantPermissions(@Param("projectId") UUID projectId, @Param("accountId") UUID accountId);

    @Override
    int audit(@Param("eventId") UUID eventId, @Param("requestId") String requestId, @Param("actor") UUID actor,
            @Param("accountId") UUID accountId, @Param("action") String action);
}
