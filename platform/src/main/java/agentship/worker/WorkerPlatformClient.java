package agentship.worker;

import com.fasterxml.jackson.databind.JsonNode;

/** Authenticated platform requests shared by the Git, Agent and archive workers. */
@FunctionalInterface
interface WorkerPlatformClient {
    JsonNode post(String path, Object body, String key) throws Exception;
}
