package agentship.platform.identity.controller;

import agentship.platform.identity.api.Tokens;
import agentship.platform.identity.application.service.IdentityService;
import agentship.platform.identity.model.dto.VerificationMessageDTO;
import agentship.platform.identity.model.record.AuthenticatedUserRecord;
import agentship.platform.identity.model.request.LoginRequest;
import agentship.platform.identity.model.request.RegistrationRequest;
import agentship.platform.identity.model.request.VerificationRequest;
import agentship.platform.identity.model.response.ContactResponse;
import agentship.platform.identity.model.response.RegistrationResponse;
import agentship.platform.identity.model.response.SessionResponse;
import agentship.platform.identity.model.response.VerificationResponse;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.SessionCookie;
import agentship.platform.web.exception.ApiException;
import agentship.platform.web.exception.ApiExceptionHandler;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class IdentityController {
    private final IdentityService identity;
    private final boolean secureCookie;

    public IdentityController(IdentityService identity, @Value("${agentship.secure-cookie}") boolean secureCookie) {
        this.identity = identity;
        this.secureCookie = secureCookie;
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

    @PostMapping("/register")
    public ResponseEntity<RegistrationResponse> register(@RequestBody RegistrationRequest input,
                                                           HttpServletRequest request) {
        return ResponseEntity.accepted().body(identity.register(input, ApiExceptionHandler.requestId(request)));
    }

    @PostMapping("/register/verify")
    public VerificationResponse verify(@RequestBody VerificationRequest proof,
                                                      HttpServletRequest request) {
        return identity.verify(proof, ApiExceptionHandler.requestId(request));
    }

    @GetMapping("/dev/registration-messages")
    public Map<String, List<VerificationMessageDTO>> developmentInbox(@RequestParam String registrationRef,
                                                                        HttpServletRequest request) {
        if (!localHost(request.getServerName()) || !localHost(request.getRemoteAddr())) {
            throw new ApiException(404, "NOT_FOUND", "The requested content was not found.");
        }
        return Map.of("messages", identity.developmentInbox(registrationRef));
    }

    @PostMapping("/login")
    public ResponseEntity<SessionResponse> login(@RequestBody LoginRequest input,
                                                        HttpServletRequest request) {
        var result = identity.login(input, ApiExceptionHandler.requestId(request));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie(result.cookie(), Duration.ofHours(12)))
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

    private static boolean localHost(String value) {
        return "127.0.0.1".equals(value) || "localhost".equalsIgnoreCase(value)
                || "::1".equals(value) || "[::1]".equals(value) || "0:0:0:0:0:0:0:1".equals(value);
    }
}
