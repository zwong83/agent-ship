package agentship.platform.identity.application.service.impl;

import agentship.platform.identity.api.Tokens;
import agentship.platform.identity.application.command.CreateAccountCommand;
import agentship.platform.identity.application.port.IdentityRepository;
import agentship.platform.identity.application.service.IdentityService;
import agentship.platform.identity.application.service.VerificationService;
import agentship.platform.identity.model.dto.UserDTO;
import agentship.platform.identity.model.dto.VerificationMessageDTO;
import agentship.platform.identity.model.record.AuthenticatedUserRecord;
import agentship.platform.identity.model.record.CredentialsRecord;
import agentship.platform.identity.model.record.LoginResultRecord;
import agentship.platform.identity.model.record.RegistrationStateRecord;
import agentship.platform.identity.model.request.LoginRequest;
import agentship.platform.identity.model.request.RegistrationRequest;
import agentship.platform.identity.model.request.VerificationRequest;
import agentship.platform.identity.model.response.ContactResponse;
import agentship.platform.identity.model.response.RegistrationResponse;
import agentship.platform.identity.model.response.SessionResponse;
import agentship.platform.identity.model.response.VerificationResponse;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.exception.ApiException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdentityServiceImpl implements IdentityService {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_-]{1,100}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final List<String> CHANNELS = List.of("email", "phone");

    private final IdentityRepository repository;
    private final PasswordEncoder passwords;
    private final VerificationService verification;
    private final String missingAccountHash;
    private final boolean requireContactVerification;

    public IdentityServiceImpl(IdentityRepository repository, PasswordEncoder passwords, VerificationService verification,
                           @Value("${agentship.require-contact-verification:false}") boolean requireContactVerification) {
        this.repository = repository;
        this.passwords = passwords;
        this.verification = verification;
        this.requireContactVerification = requireContactVerification;
        this.missingAccountHash = passwords.encode(Tokens.random());
    }

    @Override
    @Transactional
    public RegistrationResponse register(RegistrationRequest input, String requestId) {
        if (requireContactVerification) verification.requireAvailable();
        String name = requiredTrimmed(input.name(), 100);
        String username = requiredTrimmed(input.username(), 100);
        if (!USERNAME.matcher(username).matches() || !username.equals(input.username())) throw ApiException.invalid();
        String email = input.email() == null || input.email().isBlank() ? null : requiredTrimmed(input.email(), 254);
        if (email != null && !EMAIL.matcher(email).matches()) throw ApiException.invalid();
        String phone = input.phone() == null || input.phone().isBlank() ? null : normalizePhone(input.phone());
        List<String> requiredChannels = new ArrayList<>(2);
        if (email != null) requiredChannels.add("email");
        if (phone != null) requiredChannels.add("phone");
        boolean needsVerification = requireContactVerification && !requiredChannels.isEmpty();
        String password = input.password();
        if (!validPassword(password) || !password.equals(input.confirmPassword())) throw ApiException.invalid();
        String usernameKey = key(username);
        String emailKey = email == null ? null : key(email);
        String passwordHash = passwords.encode(password);

        repository.deleteExpiredIdentifiers(usernameKey, emailKey, phone);

        UUID accountId = UUID.randomUUID();
        var account = new CreateAccountCommand(accountId, name, username, usernameKey, email, emailKey,
                phone, passwordHash, needsVerification ? "pending" : "active", requireContactVerification);
        var expiry = repository.register(account)
                .orElseThrow(() -> new ApiException(409, "IDENTIFIER_UNAVAILABLE", "The registration ID filled in is not available."));

        if (!needsVerification) {
            provisionPersonalProject(accountId);
            audit(accountId, "register", requestId);
            audit(accountId, "activate_account", requestId);
            return new RegistrationResponse("active", List.of(), null, null);
        }
        String reference = Tokens.random();
        repository.createRegistrationScope(accountId, Tokens.digest(reference));
        audit(accountId, "register", requestId);
        return new RegistrationResponse("verification_required", requiredChannels, reference, expiry);
    }

    @Override
    @Transactional
    public VerificationResponse verify(VerificationRequest proof, String requestId) {
        if (!requireContactVerification) throw new ApiException(404, "NOT_FOUND", "Contact verification is currently disabled.");
        verification.requireAvailable();
        if (!Tokens.valid(proof.registrationRef()) || proof.channel() == null || !CHANNELS.contains(proof.channel())
                || proof.code() == null || !proof.code().matches("[0-9]{8}")) throw proofRejected();

        var ids = repository.lockRegistration(Tokens.digest(proof.registrationRef()));
        if (ids.isEmpty()) throw proofRejected();
        var state = state(proof.registrationRef()).orElseThrow(IdentityServiceImpl::proofRejected);
        if (proof.channel().equals("email") ? !state.emailRequired() : !state.phoneRequired()) throw proofRejected();
        if (!Tokens.equal(verification.code(proof.registrationRef(), proof.channel()), proof.code())) throw proofRejected();

        if (proof.channel().equals("email") ? state.emailVerified() : state.phoneVerified()) {
            return verificationResult(state);
        }

        var changed = repository.verify(proof.channel(), state.accountId())
                .orElseThrow(IdentityServiceImpl::proofRejected);

        if (changed.status().equals("active")) provisionPersonalProject(changed.accountId());
        audit(changed.accountId(), changed.status().equals("active") ? "activate_account" : "verify_contact", requestId);
        return verificationResult(changed);
    }

    @Override
    public List<VerificationMessageDTO> developmentInbox(String reference) {
        if (!requireContactVerification || !verification.enabled()) throw new ApiException(404, "NOT_FOUND", "The requested content was not found.");
        var state = state(reference).orElseThrow(IdentityServiceImpl::proofRejected);
        if (!state.status().equals("pending")) return List.of();
        List<VerificationMessageDTO> messages = new ArrayList<>(2);
        if (state.emailRequired() && !state.emailVerified()) messages.add(new VerificationMessageDTO("email", verification.code(reference, "email")));
        if (state.phoneRequired() && !state.phoneVerified()) messages.add(new VerificationMessageDTO("phone", verification.code(reference, "phone")));
        return messages;
    }

    @Override
    @Transactional
    public LoginResultRecord login(LoginRequest input, String requestId) {
        String identifier = requiredTrimmed(input.identifier(), 254);
        // Existing accounts may have passwords created under the previous registration policy.
        if (!boundedPassword(input.password())) throw ApiException.unauthenticated();
        var credentials = repository.credentials(identifier.contains("@"), key(identifier))
                .map(row -> new CredentialsRecord(new UserDTO(row.id(), row.displayName(), row.username()), row.passwordHash()));
        boolean matches = passwords.matches(input.password(), credentials.map(CredentialsRecord::hash).orElse(missingAccountHash));
        if (!matches || credentials.isEmpty()) throw ApiException.unauthenticated();

        UserDTO user = credentials.get().user();
        String token = Tokens.random();
        repository.createSession(UUID.randomUUID(), user.id(), Tokens.digest(token));
        audit(user.id(), "login", requestId);
        return new LoginResultRecord(new SessionResponse(user, Tokens.csrf(token)), token);
    }

    @Override
    public Optional<AuthenticatedUserRecord> authenticate(String token) {
        if (!Tokens.valid(token)) return Optional.empty();
        return repository.authenticate(Tokens.digest(token))
                .map(row -> new AuthenticatedUserRecord(new ActorRecord(row.accountId(), row.sessionId()),
                        new UserDTO(row.accountId(), row.displayName(), row.username())));
    }

    @Override
    public ContactResponse contact(ActorRecord actor) {
        return repository.contact(actor.id(), actor.sessionId())
                .map(contact -> new ContactResponse(contact.email(), contact.phone()))
                .orElseThrow(ApiException::unauthenticated);
    }

    @Override
    @Transactional
    public void logout(ActorRecord actor, String requestId) {
        int count = repository.revokeSession(actor.sessionId(), actor.id());
        repository.releaseLeases(actor.sessionId());
        if (count == 1) audit(actor.id(), "logout", requestId);
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void cleanExpired() {
        repository.cleanExpired();
    }

    private Optional<RegistrationStateRecord> state(String reference) {
        if (!Tokens.valid(reference)) return Optional.empty();
        return repository.state(Tokens.digest(reference));
    }

    private VerificationResponse verificationResult(RegistrationStateRecord state) {
        List<String> channels = new ArrayList<>(2);
        if (state.emailVerified()) channels.add("email");
        if (state.phoneVerified()) channels.add("phone");
        return new VerificationResponse(state.status().equals("active") ? "active" : "verification_required", channels);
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

    private static String normalizePhone(String value) {
        String input = requiredTrimmed(value, 40);
        if (!input.matches("[+][0-9() .-]+")) throw ApiException.invalid();
        String phone = input.replaceAll("[() .-]", "");
        if (!phone.matches("[+][1-9][0-9]{1,14}")) throw ApiException.invalid();
        return phone;
    }

    private static boolean validPassword(String password) {
        return boundedPassword(password) && password.codePointCount(0, password.length()) >= 8
                && password.matches("(?s).*[a-z].*") && password.matches("(?s).*[A-Z].*")
                && password.matches("(?s).*[0-9].*") && password.matches("(?s).*[\\p{P}\\p{S}].*");
    }

    private static boolean boundedPassword(String password) {
        if (password == null || password.length() > 256 || password.indexOf(0) >= 0) return false;
        int size = password.codePointCount(0, password.length());
        return size >= 1 && size <= 128;
    }

    private static ApiException proofRejected() {
        return new ApiException(400, "INVALID_REQUEST", "The verification code is invalid or the registration has expired.");
    }
}
