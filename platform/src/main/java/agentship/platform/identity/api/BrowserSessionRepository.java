package agentship.platform.identity.api;

import java.util.UUID;

public interface BrowserSessionRepository {
    void requireActive(UUID account, UUID session);
}
