package agentship.platform.runtime.application.converter;

import agentship.platform.runtime.application.command.RunStartCommand;

import agentship.platform.web.exception.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import java.util.UUID;

public final class RunStartConverter {
    private RunStartConverter() {}

    public static RunStartCommand parse(JsonNode body) {
        if (body == null || !body.isObject()) throw ApiException.invalid();
        Set<String> fields = Set.of("requirementId","requirementVersion","workflowId","workflowVersion",
                "workType","githubNamespace","deviceProof");
        body.fieldNames().forEachRemaining(field -> { if (!fields.contains(field)) throw ApiException.invalid(); });
        String type = text(body,"workType");
        if (!Set.of("feature","refactor","hotfix","fix").contains(type)) throw ApiException.invalid();
        String namespace = body.has("githubNamespace") ? text(body,"githubNamespace") : null;
        if (namespace != null && !namespace.matches("[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?")) {
            throw new ApiException(400,"INVALID_REQUEST","Please fill in a valid GitHub username or organization name");
        }
        JsonNode proof = body.get("deviceProof");
        if (proof == null || !proof.isObject()) throw ApiException.invalid();
        return new RunStartCommand(id(body,"requirementId"),version(body,"requirementVersion"),
                id(body,"workflowId"),version(body,"workflowVersion"),type,namespace,proof.deepCopy());
    }

    private static String text(JsonNode node,String field) {
        JsonNode value=node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) throw ApiException.invalid();
        return value.textValue();
    }
    private static UUID id(JsonNode node,String field) {
        String value=text(node,field);
        try {
            UUID id=UUID.fromString(value);
            if (!id.toString().equalsIgnoreCase(value)) throw ApiException.invalid();
            return id;
        } catch (IllegalArgumentException invalid) { throw ApiException.invalid(); }
    }
    private static long version(JsonNode node,String field) {
        JsonNode value=node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue()<1) throw ApiException.invalid();
        return value.longValue();
    }
}
