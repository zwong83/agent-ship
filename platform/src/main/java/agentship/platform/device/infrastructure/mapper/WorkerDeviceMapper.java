package agentship.platform.device.infrastructure.mapper;

import agentship.platform.device.api.WorkerDeviceRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WorkerDeviceMapper {
    List<WorkerDeviceRecord> authenticate(@Param("digest") byte[] digest);

    List<Map<String, Object>> requireActive(@Param("id") UUID id, @Param("lockForShare") boolean lockForShare);

    int heartbeat(@Param("status") String status, @Param("id") UUID id);
}
