package agentship.platform.runtime.infrastructure.mapper;

import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface GitStartGrantMapper {
    Map<String, Object> run(@Param("id") UUID id);

    int grant(Map<String, ?> params);
}
