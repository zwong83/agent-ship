package agentship.platform.catalog.domain.model;

public enum ConfigKindEnum {
    REQUIREMENT("requirements","requirement"),
    FLOW("flows","workflow"),
    AGENT("agents","agent");

    public final String wire;
    public final String database;

    ConfigKindEnum(String wire, String database) {
        this.wire = wire;
        this.database = database;
    }
}
