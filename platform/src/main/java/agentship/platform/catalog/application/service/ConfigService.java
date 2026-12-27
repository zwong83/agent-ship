package agentship.platform.catalog.application.service;

import agentship.platform.catalog.domain.model.ConfigKindEnum;
import agentship.platform.catalog.model.dto.AgentChoiceDTO;
import agentship.platform.catalog.model.response.ConfigPageResponse;
import agentship.platform.catalog.model.response.OwnershipReceiptResponse;
import agentship.platform.shared.model.record.ActorRecord;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;

public interface ConfigService {
    ConfigPageResponse<Map<String,Object>> listProjects(ActorRecord actor, String query, String token, Integer pageSize);

    ConfigPageResponse<Map<String,Object>> list(ActorRecord actor, ConfigKindEnum kind, UUID project, String query, String purpose,
                                         UUID requirement, String token, Integer pageSize);

    ConfigPageResponse<AgentChoiceDTO> catalog(ActorRecord actor, UUID flow, String query, String token, Integer pageSize);

    Map<String,Object> detail(ActorRecord actor, ConfigKindEnum kind, UUID id);

    Map<String,Object> create(ActorRecord actor, ConfigKindEnum kind, String requestKey, JsonNode body, String requestId);

    Map<String,Object> update(ActorRecord actor, ConfigKindEnum kind, UUID id, String requestKey, JsonNode body, String requestId);

    OwnershipReceiptResponse changeOwner(ActorRecord actor, ConfigKindEnum kind, UUID id, String requestKey, JsonNode body, String requestId);
}
