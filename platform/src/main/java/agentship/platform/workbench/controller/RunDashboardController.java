package agentship.platform.workbench.controller;

import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.workbench.application.service.RunDashboardService;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RunDashboardController {
    private final RunDashboardService dashboard;

    RunDashboardController(RunDashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping("/api/runs/{runId}")
    Map<String, Object> detail(@RequestAttribute("actor") ActorRecord actor, @PathVariable("runId") UUID run) {
        return dashboard.read(actor, run);
    }
}
