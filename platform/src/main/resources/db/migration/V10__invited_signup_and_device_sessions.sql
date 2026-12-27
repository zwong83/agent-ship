SET LOCAL search_path TO agentship_design, pg_catalog;

-- Keep legacy handles valid while allowing periods in new handles.
ALTER TABLE account DROP CONSTRAINT account_username_check;
ALTER TABLE account ADD CONSTRAINT account_username_check
    CHECK (username COLLATE "C" ~ '^[A-Za-z0-9_.-]{1,100}$');
ALTER TABLE account ADD COLUMN adult_confirmed_at timestamptz;

CREATE TABLE email_proof (
    email_key text NOT NULL,
    purpose text NOT NULL CHECK (purpose IN ('Register', 'Reset')),
    code_digest bytea NOT NULL CHECK (octet_length(code_digest) = 32),
    expires_at timestamptz NOT NULL,
    PRIMARY KEY (email_key, purpose)
);
CREATE INDEX email_proof_expiry_idx ON email_proof (expires_at);

ALTER TABLE account_session ADD COLUMN device_label text NOT NULL DEFAULT 'Browser';
ALTER TABLE account_session ADD COLUMN last_used timestamptz;
UPDATE account_session SET last_used = created_at;
ALTER TABLE account_session ALTER COLUMN last_used SET DEFAULT statement_timestamp();
ALTER TABLE account_session ALTER COLUMN last_used SET NOT NULL;
