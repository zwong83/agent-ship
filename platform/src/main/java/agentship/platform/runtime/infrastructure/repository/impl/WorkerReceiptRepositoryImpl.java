package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.domain.repository.WorkerReceiptRepository;
import agentship.platform.runtime.infrastructure.mapper.WorkerReceiptMapper;
import agentship.platform.web.RequestFields;
import agentship.platform.web.exception.ApiException;
import java.security.MessageDigest;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class WorkerReceiptRepositoryImpl implements WorkerReceiptRepository {
    private final WorkerReceiptMapper statements;

    WorkerReceiptRepositoryImpl(WorkerReceiptMapper statements) {
        this.statements = statements;
    }

    @Override
    public UUID reserve(UUID device, String scope, String key, byte[] digest) {
        if(key==null || key.isBlank() || key.length()>200 || key.indexOf(0)>=0) throw ApiException.invalid();
        var args=new Parameters("device",device).with("scope",scope).with("key",key).with("digest",digest);
        int inserted=statements.reserve(args);
        if(inserted==1) return null;
        var receipt=statements.receipt(args);
        if(!MessageDigest.isEqual(digest,(byte[])receipt.get("request_digest"))) throw RequestFields.conflict("IDEMPOTENCY_CONFLICT","The same request ID cannot be used for different task content");
        return (UUID)receipt.get("result_id");
    }
    @Override
    public void finish(UUID device, String scope, String key, String kind, UUID result) {
        statements.finish(kind, result, device, scope, key);
    }
}
