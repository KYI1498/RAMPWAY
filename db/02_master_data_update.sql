\set ON_ERROR_STOP on
-- Guarded, idempotent hull update for the identified STERN_40 test vessel.
-- It verifies vessel ID/code and the existing deck identity/dimensions before update.
\ir scripts/005_target_vessel.sql