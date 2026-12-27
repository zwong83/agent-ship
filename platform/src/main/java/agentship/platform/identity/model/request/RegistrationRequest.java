package agentship.platform.identity.model.request;

public record RegistrationRequest(String name, String username, String email, String code,
        String adult, String password, String confirmPassword) {}
