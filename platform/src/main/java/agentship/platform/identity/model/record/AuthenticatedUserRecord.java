package agentship.platform.identity.model.record;

import agentship.platform.identity.model.dto.UserDTO;
import agentship.platform.shared.model.record.ActorRecord;

public record AuthenticatedUserRecord(ActorRecord actor, UserDTO user) {}
