package agentship.platform.identity.application.port;

import agentship.platform.identity.application.command.CreateAccountCommand;
import agentship.platform.identity.model.record.BrowserSessionRecord;
import agentship.platform.identity.model.record.ContactRecord;
import agentship.platform.identity.model.record.LoginCredentialRecord;
import agentship.platform.identity.model.record.RegistrationStateRecord;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IdentityRepository {
    int deleteExpiredIdentifiers(String usernameKey, String emailKey, String phone);

    Optional<OffsetDateTime> register(CreateAccountCommand account);

    int createRegistrationScope(UUID accountId, byte[] digest);

    List<UUID> lockRegistration(byte[] digest);

    Optional<RegistrationStateRecord> verify(String channel, UUID accountId);

    Optional<LoginCredentialRecord> credentials(boolean emailLogin, String loginKey);

    int createSession(UUID sessionId, UUID accountId, byte[] digest);

    Optional<BrowserSessionRecord> authenticate(byte[] digest);

    Optional<ContactRecord> contact(UUID accountId, UUID sessionId);

    int revokeSession(UUID sessionId, UUID accountId);

    int releaseLeases(UUID sessionId);

    int cleanExpired();

    Optional<RegistrationStateRecord> state(byte[] digest);

    int createProject(UUID projectId, String name);

    int grantPermissions(UUID projectId, UUID accountId);

    int audit(UUID eventId, String requestId, UUID actor, UUID accountId, String action);
}
