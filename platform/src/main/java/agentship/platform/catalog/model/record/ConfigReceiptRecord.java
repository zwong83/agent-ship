package agentship.platform.catalog.model.record;

import java.util.UUID;

public record ConfigReceiptRecord(byte[] digest, String resultKind, UUID resultId, boolean fresh) {}
