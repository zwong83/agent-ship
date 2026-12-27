package agentship.platform.runtime.application.port;

import agentship.platform.runtime.model.record.RunRoleRecord;
import java.util.List;
import java.util.Map;

public interface RunReadRepository {
    List<Map<String, Object>> list(Map<String, ?> params);

    Boolean canChat(Map<String, ?> params);

    List<Map<String, Object>> authorizedRun(Map<String, ?> params);

    List<Map<String, Object>> stages(Map<String, ?> params);

    List<Map<String, Object>> nodes(Map<String, ?> params);

    List<Map<String, Object>> checkHistory(Map<String, ?> params);

    List<Map<String, Object>> dependencies(Map<String, ?> params);

    List<Map<String, Object>> tasks(Map<String, ?> params);

    List<Map<String, Object>> artifacts(Map<String, ?> params);

    List<RunRoleRecord> roles(Map<String, ?> params);
}
