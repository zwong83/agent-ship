package agentship.platform.identity.application.service.impl;

import agentship.platform.identity.api.Tokens;
import agentship.platform.identity.application.service.VerificationService;
import agentship.platform.web.exception.ApiException;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class LocalVerificationServiceImpl implements VerificationService {
    private final byte[] key;

    public LocalVerificationServiceImpl(@Value("${agentship.local-verification}") boolean enabled,
                             @Value("${agentship.verification-key}") String key,
                             @Value("${server.address}") String address) {
        if (!enabled) {
            this.key = null;
            return;
        }
        if (!"127.0.0.1".equals(address) && !"::1".equals(address)) {
            throw new IllegalStateException("Local verification requires a loopback bind address");
        }
        try {
            this.key = Base64.getUrlDecoder().decode(key);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Local verification requires a base64url key");
        }
        if (this.key.length < 32) throw new IllegalStateException("Local verification key must have at least 32 bytes");
    }

    @Override
    public boolean enabled() { return key != null; }

    @Override
    public void requireAvailable() {
        if (!enabled()) throw new ApiException(503, "TEMPORARILY_UNAVAILABLE", "The verification channel is temporarily unavailable.");
    }

    @Override
    public String code(String reference, String channel) {
        requireAvailable();
        long value = Integer.toUnsignedLong(ByteBuffer.wrap(Tokens.hmac(key, "registration:" + reference + ":" + channel)).getInt());
        return String.format(Locale.ROOT, "%08d", value % 100_000_000);
    }
}
