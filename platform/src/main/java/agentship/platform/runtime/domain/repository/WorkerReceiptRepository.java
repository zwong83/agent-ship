package agentship.platform.runtime.domain.repository;

import java.util.UUID;

public interface WorkerReceiptRepository {
    UUID reserve(UUID device, String scope, String key, byte[] digest);
    void finish(UUID device, String scope, String key, String kind, UUID result);
}
