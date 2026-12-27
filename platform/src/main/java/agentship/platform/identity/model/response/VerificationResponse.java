package agentship.platform.identity.model.response;

import java.util.List;

public record VerificationResponse(String status, List<String> verifiedChannels) {}
