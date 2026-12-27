package agentship.platform.runtime.model.record;

import java.util.UUID;

public record CheckTargetRecord(UUID nodeId, String name, int currentWave, String state, int automaticRepairCount,
        int manualRepairCount, int automaticRepairLimit) {}
