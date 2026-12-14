CREATE TABLE idempotency_record (
    operation       varchar(100) NOT NULL,
    idempotency_key varchar(64)  NOT NULL,
    request_hash    char(64)     NOT NULL,
    response_body   text,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (operation, idempotency_key)
);
