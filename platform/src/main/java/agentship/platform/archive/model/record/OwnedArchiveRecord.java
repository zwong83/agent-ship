package agentship.platform.archive.model.record;

import agentship.platform.runtime.api.ArchiveRunRecord;

public record OwnedArchiveRecord(ArchiveRunRecord run, ArchiveEntryRecord entry) {}
