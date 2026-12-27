package agentship.platform.runtime.infrastructure.mapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RepairMapper {
    List<Map<String, Object>> eligibleChecks(@Param("run") UUID run);

    int limitReached(Map<String, ?> params);

    Integer recheckSource(Map<String, ?> params);

    int stopRun(Map<String, ?> params);

    int stopCycle(Map<String, ?> params);

    int stopRound(Map<String, ?> params);

    int stopExecution(Map<String, ?> params);

    int cancelAttempts(Map<String, ?> params);

    Boolean actionAvailable(Map<String, ?> params);

    int startRound(Map<String, ?> params);

    List<Map<String, Object>> usedRoute(Map<String, ?> params);

    List<Map<String, Object>> activeRounds(@Param("run") UUID run);

    int finishRound(Map<String, ?> params);

    int markClaimed(Map<String, ?> params);

    Integer nextWave(Map<String, ?> params);

    int newExecution(Map<String, ?> params);

    int pendingCycle(Map<String, ?> params);

    int pendingWave(Map<String, ?> params);
}
