package agentship.worker;

public record WorkerStateRecord(String origin, String deviceId, String token, String privateKey, String name,
        String mode) {}
