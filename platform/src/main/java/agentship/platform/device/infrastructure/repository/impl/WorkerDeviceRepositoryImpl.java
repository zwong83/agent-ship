package agentship.platform.device.infrastructure.repository.impl;

import agentship.platform.device.api.WorkerDeviceRecord;
import agentship.platform.device.api.WorkerDeviceRepository;
import agentship.platform.device.infrastructure.mapper.WorkerDeviceMapper;
import agentship.platform.identity.api.Tokens;
import agentship.platform.web.exception.ApiException;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class WorkerDeviceRepositoryImpl implements WorkerDeviceRepository {
    private final WorkerDeviceMapper statements;

    WorkerDeviceRepositoryImpl(WorkerDeviceMapper statements) {
        this.statements = statements;
    }

    @Override
    public WorkerDeviceRecord authenticate(String authorization) {
        String token = authorization != null && authorization.startsWith("Bearer ") ? authorization.substring(7) : null;
        if (!Tokens.valid(token)) throw ApiException.unauthenticated();
        var devices = statements.authenticate(Tokens.digest(token));
        if (devices.isEmpty()) throw ApiException.unauthenticated();
        return devices.getFirst();
    }

    @Override
    public void requireActive(UUID device, boolean lockForShare) {
        var active = statements.requireActive(device, lockForShare);
        if (active.isEmpty()) throw ApiException.unauthenticated();
    }

    @Override
    public void heartbeat(UUID device, String codexStatus) {
        int count = statements.heartbeat(codexStatus, device);
        if (count != 1) throw ApiException.unauthenticated();
    }
}
