package agentship.platform.runtime.infrastructure.mapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RunLockMapper {
    List<UUID> requirementId(@Param("run") UUID run);

    List<Map<String, Object>> lockConfiguration(@Param("id") UUID id, @Param("skipLocked") boolean skipLocked);

    Map<String, Object> lockRun(@Param("id") UUID id);

    Boolean matchesFinalArtifact(@Param("run") UUID run, @Param("artifact") UUID artifact,
            @Param("commit") String commit);

    int archiveChanged(@Param("run") UUID run);
}
