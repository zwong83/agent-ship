package agentship.platform.identity.model.request;

public record ResetRequest(String email, String code, String password, String confirmPassword) {}
