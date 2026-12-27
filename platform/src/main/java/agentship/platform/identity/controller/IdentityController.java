package agentship.platform.identity.controller;

import agentship.platform.identity.api.Tokens;
import agentship.platform.identity.application.service.IdentityService;
import agentship.platform.identity.application.service.VerificationService;
import agentship.platform.identity.model.record.AuthenticatedUserRecord;
import agentship.platform.identity.model.request.DeactivateRequest;
import agentship.platform.identity.model.request.LoginRequest;
import agentship.platform.identity.model.request.RegistrationRequest;
import agentship.platform.identity.model.request.ResetRequest;
import agentship.platform.identity.model.request.RestoreRequest;
import agentship.platform.identity.model.request.VerificationRequest;
import agentship.platform.identity.model.response.ContactResponse;
import agentship.platform.identity.model.response.SessionResponse;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.SessionCookie;
import agentship.platform.web.exception.ApiExceptionHandler;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class IdentityController {
    private final IdentityService identity;
    private final boolean secureCookie;
    private final boolean localInbox;
    private final VerificationService verification;

    public IdentityController(IdentityService identity, VerificationService verification,
            @Value("${agentship.secure-cookie}") boolean secureCookie,
            @Value("${agentship.local-inbox}") boolean localInbox) {
        this.identity = identity;
        this.verification = verification;
        this.secureCookie = secureCookie;
        this.localInbox = localInbox;
    }

    @GetMapping("/auth/info")
    public Map<String, Boolean> authInfo() {
        return Map.of("localInbox", localInbox);
    }

    @GetMapping("/me")
    public SessionResponse me(HttpServletRequest request,
            @RequestAttribute(name = "identity", required = false) AuthenticatedUserRecord authenticated) {
        return authenticated == null ? new SessionResponse(null, null)
                : new SessionResponse(authenticated.user(), Tokens.csrf(SessionCookie.read(request)));
    }

    @GetMapping("/me/contact")
    public ContactResponse contact(@RequestAttribute ActorRecord actor) {
        return identity.contact(actor);
    }

    @PostMapping("/auth/code")
    public Map<String, Boolean> code(@RequestBody VerificationRequest input) {
        verification.send(input);
        return Map.of("accepted", true);
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, String>> register(@RequestBody RegistrationRequest input,
                                                         HttpServletRequest request) {
        identity.register(input, ApiExceptionHandler.requestId(request));
        return ResponseEntity.accepted().body(Map.of("status", "active"));
    }

    @PostMapping("/auth/reset")
    public Map<String, Boolean> reset(@RequestBody ResetRequest input, HttpServletRequest request) {
        identity.reset(input, ApiExceptionHandler.requestId(request));
        return Map.of("accepted", true);
    }

    @PostMapping("/account/deactivate")
    public ResponseEntity<Map<String, OffsetDateTime>> deactivate(@RequestAttribute ActorRecord actor,
            @RequestBody DeactivateRequest input, HttpServletRequest request) {
        var expires = identity.deactivate(actor, input, ApiExceptionHandler.requestId(request));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
                .body(Map.of("restoreUntil", expires));
    }

    @PostMapping("/auth/restore")
    public Map<String, Boolean> restore(@RequestBody RestoreRequest input, HttpServletRequest request) {
        identity.restore(input, ApiExceptionHandler.requestId(request));
        return Map.of("accepted", true);
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest input,
            @RequestAttribute(name = "actor", required = false) ActorRecord current,
            @RequestHeader(value = "User-Agent", defaultValue = "Browser") String agent, HttpServletRequest request) {
        var result = identity.login(input, current, agent, ApiExceptionHandler.requestId(request));
        if (result.devices() != null) return ResponseEntity.ok(Map.of("devices", result.devices()));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie(result.cookie(), Duration.ofDays(30)))
                .body(result.session());
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Boolean>> logout(@RequestAttribute ActorRecord actor, HttpServletRequest request) {
        identity.logout(actor, ApiExceptionHandler.requestId(request));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
                .body(Map.of("accepted", true));
    }

    private String cookie(String token, Duration duration) {
        return ResponseCookie.from(SessionCookie.NAME, token).httpOnly(true).secure(secureCookie)
                .sameSite("Strict").path("/").maxAge(duration).build().toString();
    }
}
