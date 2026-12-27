package agentship.platform.identity.application.service.impl;

import agentship.platform.identity.api.Tokens;
import agentship.platform.identity.application.command.CreateAccountCommand;
import agentship.platform.identity.application.port.IdentityRepository;
import agentship.platform.identity.application.service.IdentityService;
import agentship.platform.identity.application.service.VerificationService;
import agentship.platform.identity.model.dto.UserDTO;
import agentship.platform.identity.model.record.AuthenticatedUserRecord;
import agentship.platform.identity.model.record.LoginCredentialRecord;
import agentship.platform.identity.model.record.LoginResultRecord;
import agentship.platform.identity.model.request.DeactivateRequest;
import agentship.platform.identity.model.request.LoginRequest;
import agentship.platform.identity.model.request.RegistrationRequest;
import agentship.platform.identity.model.request.ResetRequest;
import agentship.platform.identity.model.request.RestoreRequest;
import agentship.platform.identity.model.response.ContactResponse;
import agentship.platform.identity.model.response.SessionResponse;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.exception.ApiException;
import java.text.Normalizer;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdentityServiceImpl implements IdentityService {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_.]{3,30}");
    private static final Pattern GRAPHEME = Pattern.compile("\\X");
    private final IdentityRepository repository;
    private final PasswordEncoder passwords;
    private final PasswordPolicy policy;
    private final VerificationService verification;
    private final String missingAccountHash;

    public IdentityServiceImpl(IdentityRepository repository, PasswordEncoder passwords, VerificationService verification,
                               PasswordPolicy policy) {
        this.repository = repository;
        this.passwords = passwords;
        this.verification = verification;
        this.policy = policy;
        this.missingAccountHash = passwords.encode(Tokens.random());
    }

    @Override
    @Transactional
    public void register(RegistrationRequest input, String requestId) {
        String email = verification.address(input.email());
        String name = requiredTrimmed(input.name(), 100_000);
        if (GRAPHEME.matcher(name).results().limit(51).count() > 50) throw ApiException.invalid();
        if (input.username() == null || !USERNAME.matcher(input.username()).matches()) {
            throw new ApiException(400, "INVALID_USERNAME", "Use 3–30 letters, digits, underscores or periods.");
        }
        if (!"yes".equals(input.adult())) {
            throw new ApiException(400, "AGE_REQUIRED", "Confirm that you are at least 18 years old.");
        }
        policy.validate(input.password(), input.confirmPassword());
        verification.confirm(email, "Register", input.code());
        UUID accountId = UUID.randomUUID();
        var account = new CreateAccountCommand(accountId, name, key(input.username()), email,
                passwords.encode(input.password()));
        if (repository.register(account) != 1) {
            throw new ApiException(409, "IDENTIFIER_UNAVAILABLE", "Username or email unavailable.");
        }
        provisionPersonalProject(accountId);
        audit(accountId, "register", requestId);
        audit(accountId, "verify_contact", requestId);
        audit(accountId, "activate_account", requestId);
    }

    @Override
    @Transactional
    public void reset(ResetRequest input, String requestId) {
        String email = verification.address(input.email());
        policy.validate(input.password(), input.confirmPassword());
        UUID accountId = confirmRecovery(email, "Reset", input.code());
        repository.changePassword(accountId, passwords.encode(input.password()));
        invalidateAccess(accountId, email);
        audit(accountId, "reset_password", requestId);
    }

    @Override
    @Transactional
    public OffsetDateTime deactivate(ActorRecord actor, DeactivateRequest input, String requestId) {
        var account = repository.lockDeactivation(actor.id(), actor.sessionId())
                .orElseThrow(() -> new ApiException(403, "VERIFIED_EMAIL_REQUIRED",
                        "A verified email is required to deactivate your account."));
        if (!PasswordPolicy.bounded(input.current()) || !passwords.matches(input.current(), account.passwordHash())) {
            throw new ApiException(400, "INCORRECT_PASSWORD", "Check your current password.");
        }
        var expires = repository.deactivateAccount(actor.id(), actor.sessionId())
                .orElseThrow(ApiException::unauthenticated);
        invalidateAccess(actor.id(), account.emailKey());
        audit(actor.id(), "deactivate_account", requestId);
        return expires;
    }

    @Override
    @Transactional
    public void restore(RestoreRequest input, String requestId) {
        String email = verification.address(input.email());
        UUID accountId = confirmRecovery(email, "Restore", input.code());
        if (repository.restoreAccount(accountId) != 1) throw invalidCode();
        invalidateAccess(accountId, email);
        audit(accountId, "restore_account", requestId);
    }

    private UUID confirmRecovery(String email, String purpose, String code) {
        UUID id = repository.lockRecoveryAccount(email, purpose).orElseThrow(IdentityServiceImpl::invalidCode);
        verification.confirm(email, purpose, code);
        return id;
    }

    private static ApiException invalidCode() {
        return new ApiException(400, "INVALID_CODE", "Invalid or expired verification code.");
    }

    private void invalidateAccess(UUID accountId, String email) {
        repository.clearProofs(email);
        for (var device : repository.activeDevices(accountId)) revoke(device.id(), accountId);
    }

    @Override
    @Transactional
    public LoginResultRecord login(LoginRequest input, ActorRecord current, String agent, String requestId) {
        String identifier = requiredTrimmed(input.identifier(), 254);
        // Existing accounts may have passwords created under the previous registration policy.
        if (!PasswordPolicy.bounded(input.password())) throw ApiException.unauthenticated();
        var credentials = repository.credentials(identifier.contains("@"), key(identifier));
        boolean matches = passwords.matches(input.password(), credentials.map(LoginCredentialRecord::passwordHash).orElse(missingAccountHash));
        if (!matches || credentials.isEmpty()) throw ApiException.unauthenticated();

        var row = credentials.get();
        if (row.deactivated()) {
            throw new ApiException(403, "ACCOUNT_DEACTIVATED", "This account is deactivated. Use Restore account.");
        }
        UserDTO user = new UserDTO(row.id(), row.displayName(), row.username());
        // The credential row is locked until session replacement and creation commit.
        if (current != null && current.id().equals(user.id())) revoke(current.sessionId(), user.id());
        var devices = repository.activeDevices(user.id());
        if (devices.size() >= 5) {
            if (input.replace() == null) return new LoginResultRecord(null, null, devices);
            if (devices.stream().noneMatch(device -> device.id().equals(input.replace()))
                    || !revoke(input.replace(), user.id())) {
                throw new ApiException(409, "DEVICE_CHANGED", "Device list changed. Sign in again.");
            }
            audit(user.id(), "replace_session", requestId);
            if (devices.size() > 5) return new LoginResultRecord(null, null, repository.activeDevices(user.id()));
        }
        String token = Tokens.random();
        repository.createSession(UUID.randomUUID(), user.id(), Tokens.digest(token), agent.substring(0, Math.min(200, agent.length())));
        audit(user.id(), "login", requestId);
        return new LoginResultRecord(new SessionResponse(user, Tokens.csrf(token)), token, null);
    }

    @Override
    public Optional<AuthenticatedUserRecord> authenticate(String token) {
        if (!Tokens.valid(token)) return Optional.empty();
        return repository.authenticate(Tokens.digest(token))
                .map(row -> {
                    repository.touchSession(row.sessionId());
                    return new AuthenticatedUserRecord(new ActorRecord(row.accountId(), row.sessionId()),
                        new UserDTO(row.accountId(), row.displayName(), row.username()));
                });
    }

    @Override
    public ContactResponse contact(ActorRecord actor) {
        return repository.contact(actor.id(), actor.sessionId())
                .map(contact -> new ContactResponse(contact.email(), contact.phone(), contact.emailVerified()))
                .orElseThrow(ApiException::unauthenticated);
    }

    @Override
    @Transactional
    public void logout(ActorRecord actor, String requestId) {
        if (revoke(actor.sessionId(), actor.id())) audit(actor.id(), "logout", requestId);
    }

    private boolean revoke(UUID sessionId, UUID accountId) {
        if (repository.revokeSession(sessionId, accountId) == 0) return false;
        repository.releaseLeases(sessionId);
        return true;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void cleanExpired() {
        repository.cleanProofs();
        repository.cleanExpired();
    }

    private void provisionPersonalProject(UUID accountId) {
        UUID projectId = UUID.randomUUID();
        repository.createProject(projectId, "personal workspace");
        repository.grantPermissions(projectId, accountId);
    }

    private void audit(UUID accountId, String action, String requestId) {
        repository.audit(UUID.randomUUID(), requestId,
                action.equals("register") || action.equals("verify_contact") ? null : accountId, accountId,
                action);
    }

    private static String requiredTrimmed(String value, int max) {
        if (value == null || value.isBlank() || value.codePointCount(0, value.length()) > max
                || value.indexOf(0) >= 0) throw ApiException.invalid();
        return value.strip();
    }

    private static String key(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }
}
