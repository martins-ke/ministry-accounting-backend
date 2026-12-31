ALTER TABLE monthly_reports
    ADD COLUMN report_status VARCHAR(16) NOT NULL DEFAULT 'LEGACY',
    ADD COLUMN snapshot_json LONGTEXT NULL,
    ADD COLUMN final_pdf_storage_key VARCHAR(255) NULL,
    ADD COLUMN finalized_at TIMESTAMP NULL,
    ADD COLUMN finalized_by BIGINT NULL,
    ADD CONSTRAINT fk_monthly_reports_finalized_by
        FOREIGN KEY (finalized_by) REFERENCES users (id),
    ADD INDEX idx_monthly_reports_status_period
        (report_status, report_year, report_month);

ALTER TABLE monthly_reports
    ADD CONSTRAINT chk_monthly_reports_status
        CHECK (report_status IN ('DRAFT', 'FINALIZED', 'LEGACY'));
