package agentship.platform.catalog.controller;

import agentship.platform.catalog.application.converter.ConfigKindConverter;
import agentship.platform.catalog.application.service.ConfigService;
import agentship.platform.catalog.model.dto.AgentChoiceDTO;
import agentship.platform.catalog.model.response.ConfigPageResponse;
import agentship.platform.catalog.model.response.OwnershipReceiptResponse;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.exception.ApiExceptionHandler;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ConfigController {
    private final ConfigService service;

    ConfigController(ConfigService service) {
        this.service = service;
    }

    @GetMapping("/api/projects")
    ConfigPageResponse<Map<String,Object>> projects(@RequestAttribute("actor") ActorRecord actor,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "cursor", required = false) String cursor,
            @RequestParam(name = "pageSize", required = false) Integer pageSize) {
        return service.listProjects(actor,query,cursor,pageSize);
    }

    @GetMapping("/api/catalog")
    ConfigPageResponse<AgentChoiceDTO> catalog(@RequestAttribute("actor") ActorRecord actor,
            @RequestParam(name = "flowId", required = false) UUID flow,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "cursor", required = false) String cursor,
            @RequestParam(name = "pageSize", required = false) Integer pageSize) {
        return service.catalog(actor,flow,query,cursor,pageSize);
    }

    @GetMapping("/api/objects/{kind}")
    ConfigPageResponse<Map<String,Object>> list(@RequestAttribute("actor") ActorRecord actor,
            @PathVariable("kind") String kind,
            @RequestParam(name = "projectId", required = false) UUID project,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "purpose", defaultValue = "view") String purpose,
            @RequestParam(name = "requirementId", required = false) UUID requirement,
            @RequestParam(name = "cursor", required = false) String cursor,
            @RequestParam(name = "pageSize", required = false) Integer pageSize) {
        return service.list(actor,ConfigKindConverter.fromPath(kind),project,query,purpose,requirement,cursor,pageSize);
    }

    @PostMapping("/api/objects/{kind}")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> create(@RequestAttribute("actor") ActorRecord actor,
            @PathVariable("kind") String kind, @RequestHeader("Idempotency-Key") String key,
            @RequestBody JsonNode body, HttpServletRequest request) {
        return service.create(actor,ConfigKindConverter.fromPath(kind),key,body,ApiExceptionHandler.requestId(request));
    }

    @GetMapping("/api/objects/{kind}/{objectId}")
    Map<String,Object> detail(@RequestAttribute("actor") ActorRecord actor, @PathVariable("kind") String kind,
            @PathVariable("objectId") UUID id) {
        return service.detail(actor,ConfigKindConverter.fromPath(kind),id);
    }

    @PatchMapping("/api/objects/{kind}/{objectId}")
    Map<String,Object> update(@RequestAttribute("actor") ActorRecord actor, @PathVariable("kind") String kind,
            @PathVariable("objectId") UUID id, @RequestHeader("Idempotency-Key") String key,
            @RequestBody JsonNode body, HttpServletRequest request) {
        return service.update(actor,ConfigKindConverter.fromPath(kind),id,key,body,ApiExceptionHandler.requestId(request));
    }

    @PostMapping("/api/objects/{kind}/{objectId}/ownership")
    OwnershipReceiptResponse ownership(@RequestAttribute("actor") ActorRecord actor,
            @PathVariable("kind") String kind, @PathVariable("objectId") UUID id,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body, HttpServletRequest request) {
        return service.changeOwner(actor,ConfigKindConverter.fromPath(kind),id,key,body,ApiExceptionHandler.requestId(request));
    }
}
