package agentship.platform.catalog.model.response;

import java.util.List;

public record ConfigPageResponse<T>(List<T> items, String nextCursor) {}
