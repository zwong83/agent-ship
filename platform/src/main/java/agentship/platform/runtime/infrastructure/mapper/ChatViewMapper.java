package agentship.platform.runtime.infrastructure.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ChatViewMapper {
    Map<String, Object> run(Map<String, ?> params);

    List<Map<String, Object>> messages(Map<String, ?> params);

    List<Map<String, Object>> questions(Map<String, ?> params);

    List<Map<String, Object>> targets(Map<String, ?> params);

    List<Map<String, Object>> changes(Map<String, ?> params);

    List<Map<String, Object>> failedRoles(Map<String, ?> params);

    List<Map<String, Object>> requirements(Map<String, ?> params);

    List<Map<String, Object>> reruns(Map<String, ?> params);
}
