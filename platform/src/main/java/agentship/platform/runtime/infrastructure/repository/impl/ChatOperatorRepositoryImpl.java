package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.application.command.ChatOperatorCommand;
import agentship.platform.runtime.application.port.ChatOperatorRepository;
import agentship.platform.runtime.infrastructure.mapper.ChatOperatorMapper;
import agentship.platform.runtime.model.record.ChatLeaseKeyRecord;
import agentship.platform.runtime.model.record.ChatLeaseRecord;
import agentship.platform.web.exception.ApiException;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class ChatOperatorRepositoryImpl implements ChatOperatorRepository {
    private final ChatOperatorMapper statements;

    ChatOperatorRepositoryImpl(ChatOperatorMapper statements) {
        this.statements = statements;
    }

    @Override
    public ChatLeaseRecord acquire(ChatLeaseKeyRecord key) {
        var acquired = statements.acquire(args(key, null));
        return acquired.isEmpty() ? null : acquired.getFirst();
    }

    @Override
    public String holderName(UUID run) {
        var names = statements.holderName(run);
        return names.isEmpty() ? null : names.getFirst();
    }

    @Override
    public boolean release(ChatLeaseKeyRecord key, long epoch) {
        int released = statements.release(args(key, epoch));
        return released == 1;
    }

    @Override
    public ChatLeaseRecord renew(ChatLeaseKeyRecord key, long epoch) {
        var renewed = statements.renew(args(key, epoch));
        return renewed.isEmpty() ? null : renewed.getFirst();
    }

    @Override
    public void lockLease(UUID run) {
        statements.lockLease(run);
    }

    @Override
    public boolean hasActiveLease(ChatLeaseKeyRecord key, long epoch) {
        return Boolean.TRUE.equals(statements.hasActiveLease(args(key, epoch)));
    }

    @Override
    public boolean canChat(UUID run, UUID actor) {
        return Boolean.TRUE.equals(statements.canChat(run, actor));
    }

    @Override
    public boolean isInitiator(UUID run, UUID actor) {
        return Boolean.TRUE.equals(statements.isInitiator(run, actor));
    }

    @Override
    public List<Map<String, Object>> targets(UUID run) {
        return statements.targets(run).stream().<Map<String, Object>>map(row -> Map.of(
                    "nodeId", row.nodeId(), "name", row.name(),
                    "wave", row.currentWave(), "status", row.state(),
                    "automaticRepairCount", row.automaticRepairCount(), "automaticRepairLimit", row.automaticRepairLimit(),
                    "manualRepairCount", row.manualRepairCount(), "actions",
                    "limit_reached".equals(row.state()) ? List.of("repair", "stop") : List.of("recheck"))).toList();
    }

    @Override
    public Long checkWave(UUID run, UUID check) {
        var waves = statements.checkWave(run, check);
        return waves.isEmpty() ? null : waves.getFirst();
    }

    @Override
    public List<Map<String, Object>> guests(UUID run) {
        return statements.guests(run).stream().<Map<String, Object>>map(row -> Map.of("id", row.id(),
                    "username", row.username(), "displayName", row.displayName())).toList();
    }

    @Override
    public UUID activeAccount(String username) {
        var accounts = statements.activeAccount(username);
        return accounts.isEmpty() ? null : accounts.getFirst();
    }

    @Override
    public boolean isDeputy(UUID requirement, UUID account) {
        Boolean deputy = statements.isDeputy(requirement, account);
        return Boolean.TRUE.equals(deputy);
    }

    @Override
    public void grant(UUID run, UUID target, UUID actor) {
        statements.grant(run, target, actor);
    }

    @Override
    public void revoke(UUID run, UUID target) {
        var args = Map.of("run", run, "target", target);
        statements.revoke(args);
        statements.releaseGuest(args);
    }

    @Override
    public UUID reserve(ChatOperatorCommand command) {
        var args = args(command);
        int inserted = statements.reserve(args);
        if (inserted == 1) return null;
        var existing = statements.receipt(args);
        if (!MessageDigest.isEqual(command.digest(), (byte[]) existing.get("request_digest"))) {
            throw new ApiException(409, "IDEMPOTENCY_CONFLICT", "The same request ID cannot be used for different operations.");
        }
        return (UUID) existing.get("result_id");
    }

    @Override
    public void accept(ChatOperatorCommand command, UUID receipt, UUID target, String kind, String action, String requestId) {
        statements.audit(Map.of("id", receipt, "request", requestId, "actor", command.actor(), "run", command.run(), "kind", kind, "target", target, "action", action));
        statements.accept(args(command).with("receipt", receipt));
    }

    private static Parameters args(ChatLeaseKeyRecord key, Long epoch) {
        return new Parameters("run", key.run()).with("actor", key.actor())
                .with("session", key.session()).with("tab", key.tab()).with("epoch", epoch);
    }

    private static Parameters args(ChatOperatorCommand command) {
        return new Parameters("actor", command.actor()).with("scope", command.scope())
                .with("key", command.key()).with("digest", command.digest());
    }
}
