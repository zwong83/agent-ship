package agentship.worker;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.time.Instant;

record ArchiveJobRecord(JsonNode data, String id, String run, long epoch, String ref, String base,
        String sourceCommit, Instant deadline, Instant approved) {
    ArchiveJobRecord(JsonNode data) throws IOException {
        this(data, ArchiveWorker.uuid(data.path("artifactId").asText()), ArchiveWorker.uuid(data.path("runId").asText()), data.path("epoch").asLong(),
                data.path("ref").asText(), ArchiveWorker.sha(data.path("baseCommit").asText()), ArchiveWorker.sha(data.path("sourceCommit").asText()),
                Instant.parse(data.path("deadlineAt").asText()), Instant.parse(data.path("approvedAt").asText()));
        if (epoch < 1 || !ref.equals("refs/tags/agentship/" + run + "/" + id)) throw new IOException("Invalid archive scope");
    }
}
