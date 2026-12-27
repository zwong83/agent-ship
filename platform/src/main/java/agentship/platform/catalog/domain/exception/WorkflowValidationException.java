package agentship.platform.catalog.domain.exception;

import java.util.Map;

public final class WorkflowValidationException extends IllegalArgumentException {
    private final Map<String, Object> details;

    public WorkflowValidationException(String message) {
        this(message, Map.of());
    }

    public WorkflowValidationException(String message, Map<String, Object> details) {
        super(message);
        this.details = Map.copyOf(details);
    }

    public Map<String, Object> details() {
        return details;
    }
}
