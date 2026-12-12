CREATE TABLE email_verifications (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    email           VARCHAR(255) NOT NULL,
    purpose         VARCHAR(30)  NOT NULL,
    code_hash       VARCHAR(255) NOT NULL,
    expires_at      DATETIME(6)  NOT NULL,
    verified_at     DATETIME(6)  NULL,
    used_at         DATETIME(6)  NULL,
    failed_attempts INT          NOT NULL DEFAULT 0,
    created_at      DATETIME(6)  NOT NULL,
    modified_at     DATETIME(6)  NOT NULL,
    CONSTRAINT pk_email_verifications PRIMARY KEY (id),
    INDEX idx_email_verifications_lookup (email, purpose, created_at)
) ENGINE = InnoDB;
