package agentship.platform.archive.infrastructure.mapper;

import agentship.platform.archive.model.record.ArchiveCandidateRecord;
import agentship.platform.archive.model.record.ArchiveEntryRecord;
import agentship.platform.archive.model.record.ArchiveLeaseRecord;
import agentship.platform.archive.model.record.ArchiveSourceRowRecord;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ArchiveMapper {
    int approve(Map<String, ?> params);

    int auditApproval(@Param("id") UUID id, @Param("request") String request, @Param("actor") UUID actor,
            @Param("run") UUID run, @Param("artifact") UUID artifact);

    ArchiveEntryRecord read(@Param("artifact") UUID artifact);

    List<ArchiveEntryRecord> readVisible(@Param("run") UUID run, @Param("artifacts") Set<UUID> artifacts);

    List<ArchiveCandidateRecord> candidates(@Param("device") UUID device);

    List<ArchiveSourceRowRecord> lockSource(@Param("artifact") UUID artifact, @Param("device") UUID device);

    ArchiveLeaseRecord lease(@Param("artifact") UUID artifact);

    List<UUID> ownedRun(@Param("artifact") UUID artifact, @Param("device") UUID device);

    ArchiveEntryRecord lockOwned(@Param("artifact") UUID artifact, @Param("device") UUID device);

    int pinCommit(@Param("commit") String commit, @Param("artifact") UUID artifact);

    int failed(@Param("reason") String reason, @Param("artifact") UUID artifact);

    int unknown(@Param("artifact") UUID artifact);

    int succeeded(@Param("artifact") UUID artifact);
}
