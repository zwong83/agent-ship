package agentship.platform.runtime.infrastructure.mapper;

import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WorkerReceiptMapper {
    int reserve(Map<String, ?> params);

    Map<String, Object> receipt(Map<String, ?> params);

    int finish(@Param("kind") String kind, @Param("result") UUID result, @Param("device") UUID device,
            @Param("scope") String scope, @Param("key") String key);
}
