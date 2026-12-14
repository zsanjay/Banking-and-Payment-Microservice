-- Audit trail: one row per KYC decision. Rows are only ever inserted.
CREATE TABLE kyc_status_change (
    id               uuid         PRIMARY KEY,
    customer_id      bigint       NOT NULL REFERENCES customers (id),
    customer_version integer      NOT NULL,
    previous_status  varchar(20)  NOT NULL,
    new_status       varchar(20)  NOT NULL,
    reason           varchar(500) NOT NULL,
    changed_by       varchar(255) NOT NULL,
    changed_at       timestamptz  NOT NULL,
    CONSTRAINT uq_kyc_status_change_version UNIQUE (customer_id, customer_version)
);
