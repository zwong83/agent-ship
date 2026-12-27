package agentship.platform.catalog.model.response;

import java.util.UUID;

public record OwnershipReceiptResponse(boolean accepted, boolean duplicate, UUID receiptId) {}
