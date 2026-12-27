package agentship.platform.web.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class WorkspaceController {
    @GetMapping({"/dashboard", "/login", "/register", "/reset", "/restore", "/requirements", "/requirements/{id}",
            "/flows", "/flows/{id}", "/agents", "/agents/{id}",
            "/runs", "/runs/new", "/runs/{id}", "/runs/{id}/chat", "/devices"})
    public String workspace() {
        return "forward:/index.html";
    }
}
