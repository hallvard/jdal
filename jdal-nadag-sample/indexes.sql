-- Spatial indexes for the geometry columns the sample searches. The distribution database has none,
-- so every box search reads the whole table. Run by someone who may change the database; the sample
-- itself only reads.
CREATE INDEX IF NOT EXISTS geotekniskunders_omrade_idx
    ON grunnundersokelser.geotekniskunders USING gist (omrade);
CREATE INDEX IF NOT EXISTS geotekniskborehull_posisjon_idx
    ON grunnundersokelser.geotekniskborehull USING gist (posisjon);
CREATE INDEX IF NOT EXISTS geotekniskborehullunders_posisjon_idx
    ON grunnundersokelser.geotekniskborehullunders USING gist (posisjon);
