-- challenge_id was always filled with the Flow event id (duplicate of flow_id), so it is dropped.
-- draht_id is the Draht venue id (FlowEventDto.challengeProgram.drahtId); Draht's "qualifiesTo"
-- references point at it. It is (re)filled by the next Flow API sync.
DROP INDEX IF EXISTS idx_competition_challenge_id;
ALTER TABLE competition DROP COLUMN challenge_id;

ALTER TABLE competition ADD COLUMN draht_id INTEGER;
CREATE INDEX idx_competition_draht_id ON competition (draht_id);

-- Number of teams advancing to the next competition, as announced by Draht (null = unknown).
ALTER TABLE competition ADD COLUMN qualification_spots INTEGER;
