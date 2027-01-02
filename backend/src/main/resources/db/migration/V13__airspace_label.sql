-- HeliTrack 3D Denmark - V13 Training labels (Sub-Task 3.6.3)

-- Who may see the volume. Everything until now was for all users. From now on, whoever loads a
-- volume has to say it: no default.
ALTER TABLE airspace_volume
  ADD COLUMN label VARCHAR(16) NOT NULL DEFAULT 'OPEN'
    CONSTRAINT chk_airspace_label CHECK (label IN ('OPEN', 'RESTRICTED'));

ALTER TABLE airspace_volume ALTER COLUMN label DROP DEFAULT;
