
CREATE TABLE account_setup_state (
    id BIGINT NOT NULL PRIMARY KEY,
    setup_completed BOOLEAN NOT NULL DEFAULT FALSE,
    setup_key_hash VARCHAR(255) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP NULL,
    CONSTRAINT chk_account_setup_state_id CHECK (id = 1)
);
