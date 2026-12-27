package agentship.worker;

record CodexResultRecord(String status, String artifact, String question, String verdict, String reply) {
    CodexResultRecord(String status, String artifact, String question, String verdict) { this(status, artifact, question, verdict, ""); }
}
