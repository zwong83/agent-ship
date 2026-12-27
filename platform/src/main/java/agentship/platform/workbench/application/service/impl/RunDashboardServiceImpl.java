package agentship.platform.workbench.application.service.impl;

import agentship.platform.archive.api.ArchiveQueryService;
import agentship.platform.runtime.api.RunDetailsQuery;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.workbench.application.service.RunDashboardService;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RunDashboardServiceImpl implements RunDashboardService {
    private final RunDetailsQuery runs;
    private final ArchiveQueryService archives;

    RunDashboardServiceImpl(RunDetailsQuery runs, ArchiveQueryService archives) {
        this.runs = runs;
        this.archives = archives;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> read(ActorRecord actor, UUID run) {
        var details = runs.detail(actor, run);
        archives.views(run, details.artifacts().keySet()).forEach(
                (artifact, view) -> details.artifacts().get(artifact).put("archive", view));
        return details.body();
    }
}
