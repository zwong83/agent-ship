package agentship.platform.runtime.domain.repository;

import java.util.UUID;

public interface GitStartGrantRepository {
    void grant(UUID run, UUID actor);
}
