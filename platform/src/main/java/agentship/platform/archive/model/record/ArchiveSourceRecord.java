package agentship.platform.archive.model.record;

public record ArchiveSourceRecord(ArchiveEntryRecord archive, String commit, String ref, byte[] digest) {}
