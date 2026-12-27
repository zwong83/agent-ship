SET LOCAL search_path TO agentship_design, pg_catalog;

-- Administrative revocation is never eligible for email restoration.
ALTER TABLE account DROP CONSTRAINT account_status_check;
ALTER TABLE account ADD CONSTRAINT account_status_check
    CHECK (status IN ('pending', 'active', 'deactivated', 'revoked'));
ALTER TABLE account ADD COLUMN deactivated_at timestamptz;
ALTER TABLE account ADD CONSTRAINT account_deactivation_check
    CHECK (status <> 'deactivated' OR (deactivated_at IS NOT NULL AND email_verified_at IS NOT NULL AND email IS NOT NULL));

ALTER TABLE email_proof DROP CONSTRAINT email_proof_purpose_check;
ALTER TABLE email_proof ADD CONSTRAINT email_proof_purpose_check
    CHECK (purpose IN ('Register', 'Reset', 'Restore'));
