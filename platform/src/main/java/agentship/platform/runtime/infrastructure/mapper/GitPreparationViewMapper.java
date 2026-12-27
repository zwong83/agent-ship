package agentship.platform.runtime.infrastructure.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface GitPreparationViewMapper {
    List<Map<String, Object>> task(Map<String, ?> params);

    List<Map<String, Object>> operations(Map<String, ?> params);
}
