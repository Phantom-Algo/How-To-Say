CREATE TABLE users (
    id VARCHAR(64) PRIMARY KEY,
    username VARCHAR(24) COLLATE utf8mb4_0900_bin NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE rooms (
    room_id VARCHAR(64) PRIMARY KEY,
    owner_id VARCHAR(64) NOT NULL,
    goal VARCHAR(500) NOT NULL,
    -- Clear on dissolution or expiry before reassigning a code. Never extend expires_at.
    code CHAR(6) UNIQUE,
    code_expires_at DATETIME(6) NOT NULL,
    current_round_id VARCHAR(64),
    revision INT NOT NULL DEFAULT 0,
    last_event_seq BIGINT NOT NULL DEFAULT 0,
    dissolved_at DATETIME(6),
    INDEX (code_expires_at),
    FOREIGN KEY (owner_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE room_members (
    room_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    membership_epoch BIGINT NOT NULL DEFAULT 1,
    joined_after_seq BIGINT NOT NULL,
    left_at DATETIME(6),
    PRIMARY KEY (room_id, user_id),
    INDEX (user_id, left_at),
    FOREIGN KEY (room_id) REFERENCES rooms(room_id),
    FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE join_requests (
    request_id VARCHAR(64) PRIMARY KEY,
    room_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    status ENUM('PENDING','APPROVED','REJECTED') NOT NULL,
    pending TINYINT GENERATED ALWAYS AS (IF(status='PENDING', 1, NULL)) STORED,
    UNIQUE (room_id, user_id, pending),
    INDEX (room_id, status, created_at),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (room_id) REFERENCES rooms(room_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE rounds (
    id VARCHAR(64) PRIMARY KEY,
    room_id VARCHAR(64) NOT NULL,
    number INT NOT NULL,
    phase ENUM('COLLECTING','DECIDING','PUBLISHED','VOTING','CLOSED','EMPTY','FAILED') NOT NULL,
    goal VARCHAR(500) NOT NULL,
    config_json JSON NOT NULL,
    prompt_rev INT NOT NULL,
    notice_rev INT NOT NULL,
    eligible_count INT NOT NULL CHECK (eligible_count BETWEEN 3 AND 200),
    deadline_at DATETIME(6),
    collection_closed_at DATETIME(6),
    closed_at DATETIME(6),
    active_job_id VARCHAR(64),
    proposal_json JSON,
    failure ENUM('TIMEOUT','INVALID_RESULT','UPSTREAM'),
    can_retry BOOLEAN NOT NULL DEFAULT FALSE,
    tally_json JSON,
    UNIQUE (room_id, number),
    INDEX (phase, deadline_at),
    FOREIGN KEY (room_id) REFERENCES rooms(room_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE room_events (
    room_id VARCHAR(64) NOT NULL,
    seq BIGINT NOT NULL,
    round_id VARCHAR(64) NOT NULL,
    kind VARCHAR(24) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    text VARCHAR(1200) NOT NULL,
    proposal_json JSON,
    tally_json JSON,
    PRIMARY KEY (room_id, seq),
    FOREIGN KEY (room_id) REFERENCES rooms(room_id),
    FOREIGN KEY (round_id) REFERENCES rounds(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE round_members (
    round_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    membership_epoch BIGINT NOT NULL,
    submitted BOOLEAN NOT NULL DEFAULT FALSE,
    voted BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (round_id, user_id),
    FOREIGN KEY (round_id) REFERENCES rounds(id),
    FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE answers (
    id VARCHAR(64) PRIMARY KEY,
    round_id VARCHAR(64) NOT NULL,
    entries_json JSON NOT NULL,
    FOREIGN KEY (round_id) REFERENCES rounds(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE ballots (
    id VARCHAR(64) PRIMARY KEY,
    round_id VARCHAR(64) NOT NULL,
    choice ENUM('YES','NO') NOT NULL,
    FOREIGN KEY (round_id) REFERENCES rounds(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE answer_reuse (
    room_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    membership_epoch BIGINT NOT NULL,
    source_round_id VARCHAR(64) NOT NULL,
    ciphertext BLOB NOT NULL,
    PRIMARY KEY (room_id, user_id, membership_epoch, source_round_id),
    FOREIGN KEY (room_id, user_id) REFERENCES room_members(room_id, user_id),
    FOREIGN KEY (source_round_id) REFERENCES rounds(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE decision_jobs (
    job_id VARCHAR(64) PRIMARY KEY,
    round_id VARCHAR(64) NOT NULL,
    attempt TINYINT NOT NULL CHECK (attempt IN (1,2)),
    status ENUM('PENDING','RUNNING','SUCCEEDED','FAILED','CANCELLED') NOT NULL,
    lease_until DATETIME(6),
    error_code VARCHAR(32),
    UNIQUE (round_id, attempt),
    INDEX (status, lease_until),
    FOREIGN KEY (round_id) REFERENCES rounds(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
