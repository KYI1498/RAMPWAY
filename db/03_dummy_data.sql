\set ON_ERROR_STOP on
-- TEST DATABASE ONLY. The included fixture enforces rampway_v74_fixture and an explicit opt-in.
SELECT set_config('rampway.allow_test_seed', 'on', false);
\ir ../tests/fixtures/dev-only-synth16-reproduce.sql