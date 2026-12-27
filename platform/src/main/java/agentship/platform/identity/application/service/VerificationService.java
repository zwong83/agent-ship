package agentship.platform.identity.application.service;

public interface VerificationService {
    boolean enabled();

    void requireAvailable();

    String code(String reference, String channel);
}
