ALTER TABLE rooms
    ADD COLUMN agent_session_id VARCHAR(64),
    ADD COLUMN agent_head_job_id VARCHAR(64);

CREATE TABLE agent_history_cleanup (
    session_id VARCHAR(64) PRIMARY KEY
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
