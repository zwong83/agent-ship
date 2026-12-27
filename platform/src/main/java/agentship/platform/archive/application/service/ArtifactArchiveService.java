package agentship.platform.archive.application.service;

import agentship.platform.archive.api.ArchiveQueryService;
import agentship.platform.shared.model.record.ActorRecord;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public interface ArtifactArchiveService extends ArchiveQueryService {
    Map<String, Object> approve(ActorRecord actor, UUID runId, JsonNode body, String requestId);

    Map<String, Object> poll(String authorization);

    Map<String, Object> authorize(String authorization, JsonNode body);

    Map<String, Object> result(String authorization, JsonNode body);

    Map<UUID, Map<String, Object>> views(UUID run, Set<UUID> visibleArtifacts);
}
