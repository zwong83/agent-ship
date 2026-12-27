package agentship.platform.identity.application.service;

import agentship.platform.identity.model.record.AuthenticatedUserRecord;
import agentship.platform.identity.model.record.LoginResultRecord;
import agentship.platform.identity.model.request.DeactivateRequest;
import agentship.platform.identity.model.request.LoginRequest;
import agentship.platform.identity.model.request.RegistrationRequest;
import agentship.platform.identity.model.request.ResetRequest;
import agentship.platform.identity.model.request.RestoreRequest;
import agentship.platform.identity.model.response.ContactResponse;
import agentship.platform.shared.model.record.ActorRecord;
import java.time.OffsetDateTime;
import java.util.Optional;

public interface IdentityService {
    void register(RegistrationRequest input, String requestId);

    void reset(ResetRequest input, String requestId);

    OffsetDateTime deactivate(ActorRecord actor, DeactivateRequest input, String requestId);

    void restore(RestoreRequest input, String requestId);

    LoginResultRecord login(LoginRequest input, ActorRecord current, String agent, String requestId);

    Optional<AuthenticatedUserRecord> authenticate(String token);

    ContactResponse contact(ActorRecord actor);

    void logout(ActorRecord actor, String requestId);
}
