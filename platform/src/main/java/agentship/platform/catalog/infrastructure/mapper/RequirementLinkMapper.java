package agentship.platform.catalog.infrastructure.mapper;

import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RequirementLinkMapper {
    UUID currentRepository(@Param("id") UUID id);

    int associate(@Param("repository") UUID repository, @Param("id") UUID id);

    int bumpVersion(@Param("id") UUID id);
}
