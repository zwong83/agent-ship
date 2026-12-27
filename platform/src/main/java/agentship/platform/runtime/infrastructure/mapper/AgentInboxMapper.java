package agentship.platform.runtime.infrastructure.mapper;

import agentship.platform.runtime.infrastructure.entity.AgentQuestionDO;
import agentship.platform.runtime.infrastructure.entity.ChatMessageDO;
import agentship.platform.runtime.model.record.InboxMessageRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AgentInboxMapper {
    List<InboxMessageRecord> pending(@Param("run") UUID run, @Param("task") UUID task, @Param("session") String session);

    int updateDelivery(@Param("run") UUID run, @Param("task") UUID task, @Param("session") String session,
            @Param("ids") List<UUID> ids, @Param("state") String state);

    Boolean delivered(Map<String, ?> params);

    Boolean replied(Map<String, ?> params);

    int markUnknown(@Param("run") UUID run, @Param("task") UUID task, @Param("session") String session);

    int recordQuestion(AgentQuestionDO input);

    int recordMessage(ChatMessageDO input);
}
