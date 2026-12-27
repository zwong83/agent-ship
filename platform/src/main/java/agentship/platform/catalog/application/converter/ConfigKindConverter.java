package agentship.platform.catalog.application.converter;

import agentship.platform.catalog.domain.model.ConfigKindEnum;
import agentship.platform.web.exception.ApiException;

public final class ConfigKindConverter {
    private ConfigKindConverter() {}

    public static ConfigKindEnum fromPath(String wire) {
        for (ConfigKindEnum value : ConfigKindEnum.values()) {
            if (value.wire.equals(wire)) {
                return value;
            }
        }
        throw new ApiException(400, "INVALID_REQUEST", "Invalid configuration type");
    }
}
