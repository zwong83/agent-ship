package agentship.platform.runtime.application.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;

public interface WorkerJobService {
    Map<String,Object> poll(String authorization,JsonNode body);

    Map<String,Object> authorize(String authorization,UUID task,String key,JsonNode body);

    Map<String,Object> event(String authorization,UUID task,String key,JsonNode body);
}
