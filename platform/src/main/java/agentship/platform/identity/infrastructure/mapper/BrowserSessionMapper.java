package agentship.platform.identity.infrastructure.mapper;

import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface BrowserSessionMapper {
    Boolean active(@Param("actor") UUID actor, @Param("session") UUID session);
}
