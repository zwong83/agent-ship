package agentship.platform.identity.application.service;

import agentship.platform.identity.model.dto.VerificationMessageDTO;
import agentship.platform.identity.model.record.AuthenticatedUserRecord;
import agentship.platform.identity.model.record.LoginResultRecord;
import agentship.platform.identity.model.request.LoginRequest;
import agentship.platform.identity.model.request.RegistrationRequest;
import agentship.platform.identity.model.request.VerificationRequest;
import agentship.platform.identity.model.response.ContactResponse;
import agentship.platform.identity.model.response.RegistrationResponse;
import agentship.platform.identity.model.response.VerificationResponse;
import agentship.platform.shared.model.record.ActorRecord;
import java.util.List;
import java.util.Optional;

public interface IdentityService {
    RegistrationResponse register(RegistrationRequest input, String requestId);

    VerificationResponse verify(VerificationRequest proof, String requestId);

    List<VerificationMessageDTO> developmentInbox(String reference);

    LoginResultRecord login(LoginRequest input, String requestId);

    Optional<AuthenticatedUserRecord> authenticate(String token);

    ContactResponse contact(ActorRecord actor);

    void logout(ActorRecord actor, String requestId);
}
