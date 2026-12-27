package agentship.platform.identity.model.record;

import agentship.platform.identity.model.response.SessionResponse;
import java.util.List;

public record LoginResultRecord(SessionResponse session, String cookie, List<SessionDeviceRecord> devices) {}
