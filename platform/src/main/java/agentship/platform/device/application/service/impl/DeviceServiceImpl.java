package agentship.platform.device.application.service.impl;

import agentship.platform.device.api.DeviceBindingRecord;
import agentship.platform.device.application.command.IssueChallengeCommand;
import agentship.platform.device.application.command.IssuePairingCommand;
import agentship.platform.device.application.command.RegisterDeviceCommand;
import agentship.platform.device.application.port.DeviceRepository;
import agentship.platform.device.application.service.DeviceService;
import agentship.platform.device.model.record.DeviceChallengeRecord;
import agentship.platform.device.model.record.DevicePairingRecord;
import agentship.platform.device.model.record.DeviceProofRecord;
import agentship.platform.identity.api.Tokens;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.exception.ApiException;
import agentship.protocol.device.DeviceProofCodec;
import com.fasterxml.jackson.databind.JsonNode;
import java.security.GeneralSecurityException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceServiceImpl implements DeviceService {
    private static final int PAIR_SECONDS = 300;
    private static final int CHALLENGE_SECONDS = 120;
    private static final int ONLINE_SECONDS = 30;
    private final DeviceRepository repository;

    public DeviceServiceImpl(DeviceRepository repository) { this.repository = repository; }

    @Override
    @Transactional
    public Map<String,Object> pairing(ActorRecord actor, String origin, String requestId) {
        session(actor);
        issuanceBudget(actor, "device_pairing", 20);
        String code = Tokens.random();
        UUID id = UUID.randomUUID();
        Instant expiry = Instant.now().plusSeconds(PAIR_SECONDS);
        repository.issuePairing(new IssuePairingCommand(id, actor.id(), actor.sessionId(), Tokens.digest(code), origin,
                Timestamp.from(expiry)));
        audit(actor.id(), id, "pairing_issued", requestId);
        return Map.of("code",code,"expiresAt",expiry.toString());
    }

    @Override
    @Transactional
    public Map<String,Object> challenge(ActorRecord actor, String origin) {
        session(actor);
        issuanceBudget(actor, "device_challenge", 60);
        UUID id = UUID.randomUUID();
        String nonce = Tokens.random();
        Instant expiry = Instant.now().plusSeconds(CHALLENGE_SECONDS);
        repository.issueChallenge(new IssueChallengeCommand(id, actor.id(), actor.sessionId(), DeviceProofCodec.decode(nonce), origin,
                Timestamp.from(expiry)));
        return Map.of("challengeId",id,"nonce",nonce,"expiresAt",expiry.toString());
    }

    @Override
    public Map<String,Object> devices(ActorRecord actor) {
        var ids = repository.devices(actor.id());
        return Map.of("items",ids.stream().map(this::status).toList());
    }

    @Override
    public Map<String,Object> status(UUID id) {
        var rows = repository.status(id).stream().map(row -> {
            Map<String,Object> value = new LinkedHashMap<>();
            value.put("id",id); value.put("name",row.displayName()); value.put("mode",row.mode());
            value.put("codexStatus",row.codexStatus()); value.put("connectivity",Boolean.TRUE.equals(row.online()) ? "online" : "offline");
            Timestamp seen = row.lastSeenAt();
            if (seen != null) value.put("lastSeenAt",seen.toInstant().toString());
            return value;
        }).toList();
        if (rows.isEmpty()) throw new ApiException(404,"NOT_FOUND","The device cannot be found.");
        return rows.getFirst();
    }

    @Override
    @Transactional
    public Map<String,Object> pair(JsonNode body, String origin, String requestId) {
        String code = text(body,"code",128), name = text(body,"name",120), mode = text(body,"mode",10);
        if (!Tokens.valid(code) || !List.of("demo","codex","local").contains(mode) || !"1".equals(text(body,"protocolVersion",8))) throw ApiException.invalid();
        byte[] publicKey;
        try {
            publicKey = DeviceProofCodec.decode(text(body,"proofPublicKey",1024));
            DeviceProofCodec.publicKey(publicKey);
        } catch (IllegalArgumentException | GeneralSecurityException error) { throw ApiException.invalid(); }
        var pairings = repository.lockPairing(Tokens.digest(code)).stream().map(row -> new DevicePairingRecord(row.id(),
                new ActorRecord(row.accountId(),row.sessionId()),
                row.pairedOrigin(),row.expiresAt(),row.consumedAt())).toList();
        if (pairings.isEmpty()) throw unavailablePair();
        DevicePairingRecord pairing = pairings.getFirst();
        if (pairing.consumed() != null || !pairing.expires().isAfter(Instant.now()) || !origin.equals(pairing.origin())) throw unavailablePair();
        session(pairing.actor());
        UUID id = UUID.randomUUID();
        String token = Tokens.random();
        repository.insertDevice(new RegisterDeviceCommand(id, pairing.actor().id(), name, mode, origin, Tokens.digest(token), publicKey,
                mode.equals("demo") ? "not_required" : "unknown"));
        repository.consumePairing(pairing.id());
        audit(pairing.actor().id(),id,"paired",requestId);
        return Map.of("deviceId",id,"token",token,"protocolVersion","1");
    }

    /** Must share the run-start transaction so rejected starts do not consume a challenge. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceBindingRecord consumeProof(ActorRecord actor, JsonNode proof, String origin) {
        session(actor);
        UUID deviceId = uuid(proof,"deviceId"), challengeId = uuid(proof,"challengeId");
        String signature = text(proof,"signature",1024);
        var challenges = repository.lockChallenge(challengeId, actor.id(), actor.sessionId(), origin);
        if (challenges.isEmpty()) throw invalidProof();
        DeviceChallengeRecord challenge = challenges.getFirst();
        if (challenge.consumed() != null || !challenge.expires().isAfter(Instant.now())) throw invalidProof();
        var devices = repository.lockDevice(deviceId, actor.id(), origin);
        if (devices.isEmpty()) throw invalidProof();
        DeviceProofRecord device = devices.getFirst();
        try {
            if (!DeviceProofCodec.verify(device.key(),DeviceProofCodec.message(deviceId,challengeId,
                    DeviceProofCodec.encode(challenge.nonce()),origin),signature)) throw invalidProof();
        } catch (IllegalArgumentException | GeneralSecurityException error) { throw invalidProof(); }
        if (device.seen() == null || device.seen().toInstant().isBefore(Instant.now().minusSeconds(ONLINE_SECONDS)))
            throw new ApiException(409,"DEVICE_OFFLINE","Please start the local program first, and then reconfirm to start the computer.");
        if (!device.mode().equals("demo") && !device.codex().equals("available"))
            throw new ApiException(409,"CODEX_UNAVAILABLE","The native Codex is not available yet, please check and try again.");
        repository.consumeChallenge(challengeId);
        return new DeviceBindingRecord(deviceId,device.mode());
    }

    private void issuanceBudget(ActorRecord actor, String table, int maximum) {
        repository.lockIssuance(table+":"+actor.id());
        // Table is one of two internal constants, never a request field.
        Long count = repository.countIssued(actor.id(), table.equals("device_pairing"));
        if (count != null && count >= maximum) throw new ApiException(429,"TOO_MANY_REQUESTS","Too many requests, please try again later.",Map.of("retryAfterSeconds",60));
    }

    private void session(ActorRecord actor) {
        var sessions = repository.session(actor.id(), actor.sessionId());
        if (sessions.isEmpty()) throw ApiException.unauthenticated();
    }

    private void audit(UUID actor, UUID id, String action, String requestId) {
        repository.audit(UUID.randomUUID(), requestId, actor, id, action);
    }

    private static String text(JsonNode body, String name, int max) {
        JsonNode value = body == null ? null : body.get(name);
        if (value == null || !value.isTextual() || value.asText().isBlank() || value.asText().length() > max) throw ApiException.invalid();
        return value.asText();
    }
    private static UUID uuid(JsonNode body, String name) {
        try { return UUID.fromString(text(body,name,36)); } catch (IllegalArgumentException error) { throw ApiException.invalid(); }
    }
    private static ApiException unavailablePair() { return new ApiException(409,"PAIRING_UNAVAILABLE","The pairing code is invalid, used or expired, please generate again."); }
    private static ApiException invalidProof() { return new ApiException(409,"DEVICE_PROOF_INVALID","The device confirmation is invalid or expired, please reconfirm the initiating computer."); }
}
