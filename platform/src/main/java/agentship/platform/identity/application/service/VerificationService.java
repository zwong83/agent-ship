package agentship.platform.identity.application.service;

import agentship.platform.identity.api.Tokens;
import agentship.platform.identity.application.port.IdentityRepository;
import agentship.platform.identity.model.request.VerificationRequest;
import agentship.platform.web.exception.ApiException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VerificationService {
    private final IdentityRepository repository;
    private final MailSender sender;
    private final String from;
    private final Set<String> invitations;

    public VerificationService(IdentityRepository repository, MailSender sender,
            @Value("${agentship.mail-from}") String from, @Value("${agentship.invites}") String invites) {
        this.repository = repository;
        this.sender = sender;
        this.from = from;
        this.invitations = Arrays.stream(invites.split(",")).map(String::strip)
                .map(value -> value.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    public String address(String raw) {
        if (raw == null || raw.length() > 254 || raw.indexOf(0) >= 0
                || !raw.matches("[^\\s@,;<>]+@[^\\s@,;<>]+\\.[^\\s@,;<>]+")) {
            throw new ApiException(400, "INVALID_EMAIL", "Enter a valid email.");
        }
        return raw.toLowerCase(Locale.ROOT);
    }

    @Transactional
    public void send(VerificationRequest request) {
        String email = address(request.email());
        String purpose = request.purpose();
        if (purpose == null || !Set.of("Register", "Reset", "Restore").contains(purpose)) throw ApiException.invalid();
        if (from.isBlank()) throw unavailable();
        boolean eligible = "Register".equals(purpose)
                ? invitations.contains(email) && !repository.emailTaken(email)
                : repository.lockRecoveryAccount(email, purpose).isPresent();
        if (!eligible) return;

        String code = Tokens.random().substring(0, 12);
        repository.storeProof(email, purpose, Tokens.digest(code));
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("AgentShip · " + purpose + " verification");
        message.setText("Your AgentShip code is " + code + "\n\nValid for 15 minutes. Do not share this code.");
        try {
            sender.send(message);
        } catch (MailException failure) {
            throw unavailable();
        }
    }

    public void confirm(String email, String purpose, String code) {
        if (("Register".equals(purpose) && !invitations.contains(email))
                || code == null || code.strip().length() != 12
                || repository.consumeProof(email, purpose, Tokens.digest(code.strip())) != 1) {
            throw new ApiException(400, "INVALID_CODE", "Invalid or expired verification code.");
        }
    }

    private static ApiException unavailable() {
        return new ApiException(503, "MAIL_UNAVAILABLE", "Email delivery is unavailable. Try again later.");
    }
}
