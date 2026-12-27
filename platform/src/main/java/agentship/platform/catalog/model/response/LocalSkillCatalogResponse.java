package agentship.platform.catalog.model.response;

import agentship.platform.catalog.model.record.LocalSkillRecord;
import java.util.List;

public record LocalSkillCatalogResponse(String status, String source, List<LocalSkillRecord> items, int skipped,
        boolean truncated) {}
