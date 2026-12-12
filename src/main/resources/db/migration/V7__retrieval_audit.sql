CREATE TABLE retrieval_audit (
                                 id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                                 occurred_at  timestamptz NOT NULL DEFAULT now(),
                                 user_sub     text        NOT NULL,
                                 mode         text        NOT NULL,
                                 chunk_ids    UUID[]         NOT NULL
);
CREATE INDEX idx_audit_user_time ON retrieval_audit (user_sub, occurred_at DESC);