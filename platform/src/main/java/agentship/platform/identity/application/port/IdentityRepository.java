package agentship.platform.identity.application.port;

import agentship.platform.identity.application.command.CreateAccountCommand;
import agentship.platform.identity.model.record.BrowserSessionRecord;
import agentship.platform.identity.model.record.ContactRecord;
import agentship.platform.identity.model.record.DeactivationRecord;
import agentship.platform.identity.model.record.LoginCredentialRecord;
import agentship.platform.identity.model.record.SessionDeviceRecord;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IdentityRepository {
    boolean emailTaken(String email);

    Optional<UUID> lockRecoveryAccount(String email, String purpose);

    int storeProof(String email, String purpose, byte[] digest);

    int consumeProof(String email, String purpose, byte[] digest);

    int register(CreateAccountCommand account);

    Optional<DeactivationRecord> lockDeactivation(UUID accountId, UUID sessionId);

    Optional<OffsetDateTime> deactivateAccount(UUID accountId, UUID sessionId);

    int restoreAccount(UUID accountId);

    int clearProofs(String email);

    int changePassword(UUID accountId, String hash);

    Optional<LoginCredentialRecord> credentials(boolean emailLogin, String loginKey);

    List<SessionDeviceRecord> activeDevices(UUID accountId);

    int createSession(UUID sessionId, UUID accountId, byte[] digest, String label);

    int touchSession(UUID sessionId);

    Optional<BrowserSessionRecord> authenticate(byte[] digest);

    Optional<ContactRecord> contact(UUID accountId, UUID sessionId);

    int revokeSession(UUID sessionId, UUID accountId);

    int releaseLeases(UUID sessionId);

    int cleanExpired();

    int cleanProofs();

    int createProject(UUID projectId, String name);

    int grantPermissions(UUID projectId, UUID accountId);

    int audit(UUID eventId, String requestId, UUID actor, UUID accountId, String action);
}
