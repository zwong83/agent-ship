package agentship.platform.runtime.model.record;

import java.util.UUID;

public record AppliedChatActionRecord(UUID target, String kind, boolean advance) {}
