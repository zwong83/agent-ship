package agentship.platform.runtime.infrastructure.mapper;

import agentship.platform.runtime.model.record.ChatGuestRecord;
import agentship.platform.runtime.model.record.ChatLeaseRecord;
import agentship.platform.runtime.model.record.CheckTargetRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChatOperatorMapper {
    List<ChatLeaseRecord> acquire(Map<String, ?> params);

    List<String> holderName(@Param("run") UUID run);

    int release(Map<String, ?> params);

    List<ChatLeaseRecord> renew(Map<String, ?> params);

    List<Map<String, Object>> lockLease(@Param("run") UUID run);

    Boolean hasActiveLease(Map<String, ?> params);

    Boolean canChat(@Param("run") UUID run, @Param("actor") UUID actor);

    Boolean isInitiator(@Param("run") UUID run, @Param("actor") UUID actor);

    List<CheckTargetRecord> targets(@Param("run") UUID run);

    List<Long> checkWave(@Param("run") UUID run, @Param("check") UUID check);

    List<ChatGuestRecord> guests(@Param("run") UUID run);

    List<UUID> activeAccount(@Param("name") String name);

    Boolean isDeputy(@Param("requirement") UUID requirement, @Param("target") UUID target);

    int grant(@Param("run") UUID run, @Param("target") UUID target, @Param("actor") UUID actor);

    int revoke(Map<String, ?> params);

    int releaseGuest(Map<String, ?> params);

    int reserve(Map<String, ?> params);

    Map<String, Object> receipt(Map<String, ?> params);

    int audit(Map<String, ?> params);

    int accept(Map<String, ?> params);
}
