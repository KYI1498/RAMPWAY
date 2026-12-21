\set ON_ERROR_STOP on
-- psql runner for the branch's guarded, repeatable schema migrations.
-- Run after taking a target-database backup. This file does not seed data.
\ir migrations/001_equipment_config.sql
\ir migrations/002_plate_camera_columns.sql
\ir migrations/003_exact_placement_coordinates.sql
\ir migrations/004_vessel_depth.sql