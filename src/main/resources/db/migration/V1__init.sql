-- Participants of the system (banks). All names are fictional.
create table banks (
    code        varchar(8)     primary key,
    name        varchar(100)   not null,
    -- How far the bank's unsettled net position may go below zero between settlement sessions.
    debit_limit numeric(14, 2) not null check (debit_limit >= 0)
);

create table accounts (
    id               bigint generated always as identity primary key,
    bank_code        varchar(8)     not null references banks (code),
    iban             varchar(28)    not null unique,
    holder_name      varchar(100)   not null,
    holder_type      varchar(10)    not null check (holder_type in ('PERSON', 'BUSINESS')),
    balance          numeric(14, 2) not null check (balance >= 0),
    azqr_merchant_id varchar(28) unique,
    notify_url       varchar(300),
    webhook_secret   varchar(64),
    created_at       timestamptz    not null default now()
);

-- An alias points to one account: a phone number, e-mail, FIN or VÖEN instead of an IBAN.
create table aliases (
    id         bigint generated always as identity primary key,
    type       varchar(10)  not null check (type in ('PHONE', 'EMAIL', 'FIN', 'VOEN')),
    value      varchar(100) not null,
    account_id bigint       not null references accounts (id),
    unique (type, value)
);

create table settlement_sessions (
    id            bigint generated always as identity primary key,
    business_date date           not null,
    sequence      integer        not null,
    cutoff        timestamptz    not null,
    payment_count integer        not null,
    gross_amount  numeric(16, 2) not null,
    created_at    timestamptz    not null,
    unique (business_date, sequence)
);

create table settlement_positions (
    session_id bigint         not null references settlement_sessions (id),
    bank_code  varchar(8)     not null references banks (code),
    sent       numeric(16, 2) not null,
    received   numeric(16, 2) not null,
    net        numeric(16, 2) not null,
    primary key (session_id, bank_code)
);

create table payments (
    id                    uuid           primary key,
    client_id             varchar(40)    not null,
    kind                  varchar(10)    not null check (kind in ('TRANSFER', 'REQUEST', 'QR')),
    status                varchar(10)    not null check (status in ('PENDING', 'COMPLETED', 'REJECTED')),
    reject_reason         varchar(30),
    debtor_account_id     bigint references accounts (id),
    debtor_bank           varchar(8) references banks (code),
    creditor_account_id   bigint         not null references accounts (id),
    creditor_bank         varchar(8)     not null references banks (code),
    amount                numeric(14, 2) not null check (amount > 0),
    reference             varchar(35),
    created_at            timestamptz    not null,
    expires_at            timestamptz,
    completed_at          timestamptz,
    settlement_session_id bigint references settlement_sessions (id)
);
create index payments_unsettled_idx on payments (status, settlement_session_id) where settlement_session_id is null;
create index payments_debtor_idx on payments (debtor_account_id, completed_at);
create index payments_creditor_idx on payments (creditor_account_id, completed_at);

-- One row per (client, Idempotency-Key): the first response is stored and replayed for retries.
create table idempotency_records (
    client_id       varchar(40)  not null,
    idempotency_key varchar(100) not null,
    request_hash    varchar(64)  not null,
    response_status integer      not null,
    response_body   text         not null,
    created_at      timestamptz  not null,
    primary key (client_id, idempotency_key)
);

-- Transactional outbox: written in the same transaction as the payment, sent afterwards, retried on failure.
create table webhook_deliveries (
    id              uuid         primary key,
    payment_id      uuid         not null references payments (id),
    account_id      bigint       not null references accounts (id),
    url             varchar(300) not null,
    event           varchar(30)  not null,
    payload         text         not null,
    status          varchar(10)  not null check (status in ('PENDING', 'DELIVERED', 'FAILED')),
    attempts        integer      not null default 0,
    last_error      varchar(300),
    next_attempt_at timestamptz  not null,
    created_at      timestamptz  not null
);
create index webhook_due_idx on webhook_deliveries (status, next_attempt_at);
