package agentship.platform.identity.model.record;

import agentship.platform.identity.model.response.SessionResponse;

public record LoginResultRecord(SessionResponse session, String cookie) {}
