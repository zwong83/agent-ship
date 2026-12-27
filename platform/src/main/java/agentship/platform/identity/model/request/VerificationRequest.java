package agentship.platform.identity.model.request;

public record VerificationRequest(String registrationRef, String channel, String code) {}
