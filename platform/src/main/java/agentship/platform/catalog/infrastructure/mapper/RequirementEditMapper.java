package agentship.platform.catalog.infrastructure.mapper;

import java.util.Map;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface RequirementEditMapper {
    int revise(Map<String, ?> params);

    int bumpVersion(Map<String, ?> params);
}
