ALTER TABLE rooms ADD COLUMN created_at DATETIME(6) NULL;

-- Before V3, a room's initial code expired exactly 300 seconds after creation.
-- Clearing an expired code never changed its expiry time.
UPDATE rooms SET created_at = code_expires_at - INTERVAL 300 SECOND WHERE created_at IS NULL;

ALTER TABLE rooms MODIFY COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);
