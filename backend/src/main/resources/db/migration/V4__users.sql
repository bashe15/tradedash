-- People who use TradeDash. Passwords are stored only as BCrypt hashes.
CREATE TABLE users (
    id            UUID          PRIMARY KEY,
    username      VARCHAR(50)   NOT NULL UNIQUE,  -- stored lowercase
    password_hash VARCHAR(100)  NOT NULL,
    first_name    VARCHAR(100)  NOT NULL,
    last_name     VARCHAR(100)  NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL,
    updated_at    TIMESTAMPTZ   NOT NULL
);
