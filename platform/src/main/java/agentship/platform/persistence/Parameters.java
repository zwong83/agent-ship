package agentship.platform.persistence;

import java.util.HashMap;
import java.util.Map;

/** Named inputs for statements that share values or bind nullable columns. */
public final class Parameters extends HashMap<String, Object> {
    public Parameters() {}

    public Parameters(String name, Object value) {
        put(name, value);
    }

    public Parameters(Map<String, ?> values) {
        super(values);
    }

    public Parameters with(String name, Object value) {
        put(name, value);
        return this;
    }
}
