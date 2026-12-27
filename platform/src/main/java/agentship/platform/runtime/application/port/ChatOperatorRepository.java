package agentship.platform.runtime.application.port;

import agentship.platform.runtime.application.command.ChatOperatorCommand;
import agentship.platform.runtime.model.record.ChatLeaseKeyRecord;
import agentship.platform.runtime.model.record.ChatLeaseRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface ChatOperatorRepository {
    ChatLeaseRecord acquire(ChatLeaseKeyRecord key);
    String holderName(UUID run);
    boolean release(ChatLeaseKeyRecord key, long epoch);
    ChatLeaseRecord renew(ChatLeaseKeyRecord key, long epoch);
    void lockLease(UUID run);
    boolean hasActiveLease(ChatLeaseKeyRecord key, long epoch);
    boolean canChat(UUID run, UUID actor);
    boolean isInitiator(UUID run, UUID actor);
    List<Map<String, Object>> targets(UUID run);
    Long checkWave(UUID run, UUID check);
    List<Map<String, Object>> guests(UUID run);
    UUID activeAccount(String username);
    boolean isDeputy(UUID requirement, UUID account);
    void grant(UUID run, UUID target, UUID actor);
    void revoke(UUID run, UUID target);
    UUID reserve(ChatOperatorCommand command);
    void accept(ChatOperatorCommand command, UUID receipt, UUID target, String kind, String action, String requestId);
}
