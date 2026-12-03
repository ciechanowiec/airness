-- The identity provider signs people in, so an account no longer holds a password, a lock or a standing of
-- its own. It is known by the subject the provider names it with, which is empty until its first sign-in
-- binds it: an account the demonstration writes waits for that. The unique index skips the empty subject,
-- which several such accounts may hold at once.
ALTER TABLE app_user ADD COLUMN sub VARCHAR(255) NOT NULL DEFAULT '';
ALTER TABLE app_user ALTER COLUMN sub DROP DEFAULT;
CREATE UNIQUE INDEX app_user_sub ON app_user (sub) WHERE sub <> '';
ALTER TABLE app_user DROP COLUMN password_hash, DROP COLUMN failed_attempts, DROP COLUMN locked_until,
    DROP COLUMN enabled;

-- When each account last signed in. An account that never signed in has no row.
CREATE TABLE user_sign_in (
    user_id BIGINT PRIMARY KEY REFERENCES app_user (id),
    signed_in_at TIMESTAMP WITH TIME ZONE NOT NULL
);

-- The sessions, kept in the database so that every instance of the application reads the same ones and a
-- restart signs nobody out. The tables are the PostgreSQL schema Spring Session ships, with the principal
-- as wide as an address.
CREATE TABLE spring_session (
    primary_id CHAR(36) NOT NULL,
    session_id CHAR(36) NOT NULL,
    creation_time BIGINT NOT NULL,
    last_access_time BIGINT NOT NULL,
    max_inactive_interval INT NOT NULL,
    expiry_time BIGINT NOT NULL,
    principal_name VARCHAR(180),
    CONSTRAINT spring_session_pk PRIMARY KEY (primary_id)
);

CREATE UNIQUE INDEX spring_session_ix1 ON spring_session (session_id);
CREATE INDEX spring_session_ix2 ON spring_session (expiry_time);
CREATE INDEX spring_session_ix3 ON spring_session (principal_name);

CREATE TABLE spring_session_attributes (
    session_primary_id CHAR(36) NOT NULL,
    attribute_name VARCHAR(200) NOT NULL,
    attribute_bytes BYTEA NOT NULL,
    CONSTRAINT spring_session_attributes_pk PRIMARY KEY (session_primary_id, attribute_name),
    CONSTRAINT spring_session_attributes_fk FOREIGN KEY (session_primary_id)
        REFERENCES spring_session (primary_id) ON DELETE CASCADE
);
