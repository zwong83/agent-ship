package agentship.platform.identity.model.request;

public record RegistrationRequest(String name, String username, String phone, String email, String password,
        String confirmPassword) {}
