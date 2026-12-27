package agentship.platform.catalog.application.service;

import agentship.platform.catalog.model.response.LocalSkillCatalogResponse;

public interface LocalSkillCatalogService {
    LocalSkillCatalogResponse read(boolean localRequest);
}
