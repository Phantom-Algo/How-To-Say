ALTER TABLE rooms
    ADD COLUMN notice VARCHAR(500) NOT NULL DEFAULT '',
    ADD COLUMN notice_rev INT NOT NULL DEFAULT 0;

UPDATE rooms r JOIN rounds rd ON rd.id = r.current_round_id
SET r.notice = COALESCE(JSON_UNQUOTE(JSON_EXTRACT(rd.config_json, '$.notice')), ''),
    r.notice_rev = rd.notice_rev;

-- A standalone notice can be sent before the first round.
ALTER TABLE room_events MODIFY COLUMN round_id VARCHAR(64) NULL;
