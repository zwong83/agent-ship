package agentship.worker;

interface GitProvider {
    @FunctionalInterface interface WriteGuard { void check() throws Exception; }
    GitRepositoryRecord findRepository(String name, String requirementId, boolean requireMarker) throws Exception;
    void createRepository(String name, String requirementId, WriteGuard guard) throws Exception;
    String reference(GitRepositoryRecord repository, String branch) throws Exception;
    void createReference(GitRepositoryRecord repository, String branch, String commit, WriteGuard guard) throws Exception;
    final class ProviderException extends Exception {
        final String code;
        final boolean unknown;
        ProviderException(String code, boolean unknown) { super(code); this.code=code; this.unknown=unknown; }
    }
}
