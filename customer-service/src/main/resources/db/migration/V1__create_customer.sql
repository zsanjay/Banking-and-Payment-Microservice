CREATE TABLE customer (
    id                  uuid         PRIMARY KEY,
    external_id         varchar(64)  NOT NULL,
    first_name          varchar(100) NOT NULL,
    last_name           varchar(100) NOT NULL,
    email               varchar(254) NOT NULL,
    phone               varchar(16)  NOT NULL,
    nationality         varchar(2)   NOT NULL,
    address_line1       varchar(200) NOT NULL,
    address_line2       varchar(200),
    address_city        varchar(100) NOT NULL,
    address_state       varchar(100),
    address_postal_code varchar(20),
    address_country     varchar(2)   NOT NULL,
    kyc_status          varchar(20)  NOT NULL CHECK (kyc_status IN ('PENDING', 'VERIFIED', 'REJECTED')),
    version             bigint       NOT NULL,
    created_at          timestamptz  NOT NULL,
    CONSTRAINT uq_customer_external_id UNIQUE (external_id)
);

-- Email is unique ignoring case.
CREATE UNIQUE INDEX uq_customer_email ON customer (lower(email));
