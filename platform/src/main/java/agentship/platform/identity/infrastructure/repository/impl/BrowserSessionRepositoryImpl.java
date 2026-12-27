package agentship.platform.identity.infrastructure.repository.impl;

import agentship.platform.identity.api.BrowserSessionRepository;
import agentship.platform.identity.infrastructure.mapper.BrowserSessionMapper;
import agentship.platform.web.exception.ApiException;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class BrowserSessionRepositoryImpl implements BrowserSessionRepository {
    private final BrowserSessionMapper statements;

    BrowserSessionRepositoryImpl(BrowserSessionMapper statements) {
        this.statements = statements;
    }

    @Override
    public void requireActive(UUID account, UUID session) {
        Boolean active = statements.active(account, session);
        if (!Boolean.TRUE.equals(active)) throw ApiException.unauthenticated();
    }
}
