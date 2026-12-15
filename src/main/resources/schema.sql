-- Domain tables (SPEC 6.7). Idempotent: runs on every start against the H2 file database.

CREATE TABLE IF NOT EXISTS customer (
    id    VARCHAR(32)  PRIMARY KEY,
    name  VARCHAR(100) NOT NULL,
    email VARCHAR(200) NOT NULL
);

CREATE TABLE IF NOT EXISTS book (
    id       VARCHAR(32)   PRIMARY KEY,
    title    VARCHAR(200)  NOT NULL,
    category VARCHAR(16)   NOT NULL CHECK (category IN ('KIDS', 'EDUCATION', 'SCIENCE', 'IT')),
    price    DECIMAL(8, 2) NOT NULL
);

CREATE TABLE IF NOT EXISTS customer_order (
    id           VARCHAR(16)  PRIMARY KEY,
    customer_id  VARCHAR(32)  NOT NULL REFERENCES customer (id),
    status       VARCHAR(16)  NOT NULL
        CHECK (status IN ('PROCESSING', 'SHIPPED', 'DELIVERED', 'DELAYED', 'CANCELLED')),
    ordered_at   TIMESTAMP    NOT NULL,
    delivered_at TIMESTAMP,
    address      VARCHAR(300) NOT NULL
);

CREATE TABLE IF NOT EXISTS order_line (
    order_id VARCHAR(16) NOT NULL REFERENCES customer_order (id),
    book_id  VARCHAR(32) NOT NULL REFERENCES book (id),
    qty      INT         NOT NULL CHECK (qty > 0),
    PRIMARY KEY (order_id, book_id)
);

CREATE TABLE IF NOT EXISTS shipment (
    order_id      VARCHAR(16)  PRIMARY KEY REFERENCES customer_order (id),
    carrier       VARCHAR(50)  NOT NULL,
    tracking_no   VARCHAR(50)  NOT NULL,
    last_event    VARCHAR(200) NOT NULL,
    last_event_at TIMESTAMP    NOT NULL,
    eta           DATE
);

CREATE TABLE IF NOT EXISTS approval_request (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_id  VARCHAR(64)  NOT NULL,
    customer_id VARCHAR(32)  NOT NULL REFERENCES customer (id),
    run_id      VARCHAR(64)  NOT NULL,
    action_json CLOB         NOT NULL,
    status      VARCHAR(16)  NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'DECLINED')),
    staff_note  VARCHAR(1000),
    created_at  TIMESTAMP    NOT NULL,
    decided_at  TIMESTAMP
);

-- One run proposes at most one action: creating the approval again when the run resumes is
-- harmless. An index, not a table constraint, so it also reaches an existing database file.
CREATE UNIQUE INDEX IF NOT EXISTS approval_run_idx ON approval_request (run_id);
CREATE INDEX IF NOT EXISTS approval_session_idx ON approval_request (session_id, status);

-- approval_id is unique: one approval can never create two refunds.
CREATE TABLE IF NOT EXISTS refund (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    approval_id BIGINT        NOT NULL UNIQUE REFERENCES approval_request (id),
    order_id    VARCHAR(16)   NOT NULL REFERENCES customer_order (id),
    book_id     VARCHAR(32)   NOT NULL REFERENCES book (id),
    reason      VARCHAR(16)   NOT NULL CHECK (reason IN ('DAMAGED', 'NOT_RECEIVED', 'WRONG_ITEM')),
    amount      DECIMAL(8, 2) NOT NULL,
    status      VARCHAR(16)   NOT NULL,
    created_at  TIMESTAMP     NOT NULL
);

CREATE TABLE IF NOT EXISTS escalation (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_id  VARCHAR(64) NOT NULL,
    customer_id VARCHAR(32) NOT NULL REFERENCES customer (id),
    priority    VARCHAR(16) NOT NULL,
    summary     CLOB,
    triage_json CLOB,
    status      VARCHAR(16) NOT NULL,
    created_at  TIMESTAMP   NOT NULL
);

CREATE TABLE IF NOT EXISTS transcript (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_id    VARCHAR(64) NOT NULL,
    author        VARCHAR(20) NOT NULL CHECK (author IN ('CUSTOMER', 'SUPPORT_ASSISTANT', 'STAFF', 'SYSTEM')),
    text          CLOB        NOT NULL,
    metadata_json CLOB,
    created_at    TIMESTAMP   NOT NULL
);

CREATE INDEX IF NOT EXISTS transcript_session_idx ON transcript (session_id, id);

-- One row per chat: the first message binds the browser session to its customer, so tools can
-- find the customer from the session id (the model never supplies it).
CREATE TABLE IF NOT EXISTS chat_session (
    session_id  VARCHAR(64) PRIMARY KEY,
    customer_id VARCHAR(32) NOT NULL REFERENCES customer (id),
    created_at  TIMESTAMP   NOT NULL
);

-- At most one escalation per session (SPEC 4.3), even if the step that creates it runs again.
CREATE UNIQUE INDEX IF NOT EXISTS escalation_session_idx ON escalation (session_id);

-- The thread of an open ticket: later customer messages and staff replies.
CREATE TABLE IF NOT EXISTS escalation_message (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    escalation_id BIGINT      NOT NULL REFERENCES escalation (id),
    author        VARCHAR(16) NOT NULL CHECK (author IN ('CUSTOMER', 'STAFF')),
    text          CLOB        NOT NULL,
    created_at    TIMESTAMP   NOT NULL
);

CREATE INDEX IF NOT EXISTS escalation_message_idx ON escalation_message (escalation_id, id);
