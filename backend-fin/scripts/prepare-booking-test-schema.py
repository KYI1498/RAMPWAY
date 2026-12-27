"""Extract schema without dump database-switch commands or customer data. Does not connect to PostgreSQL."""
import argparse
import re
from pathlib import Path


def extract_schema(source: str) -> str:
    blocks = []
    for block in re.split(r"(?=--\n-- (?:Data for )?Name:)", source):
        header = block.split("\n--\n", 1)[0]
        if re.search(r"Type: (DATABASE|TABLE DATA|SEQUENCE SET)", header) or "Name: DATABASE " in header:
            continue
        blocks.append("\n".join(line for line in block.splitlines() if not line.startswith("\\")))
    result = "\n".join(blocks)
    if re.search(r"(?im)^(CREATE DATABASE|ALTER DATABASE|COMMENT ON DATABASE|INSERT INTO|COPY |\\connect)", result):
        raise ValueError("Unsafe database switch or data statement in extracted schema")
    if "SEQUENCE NAME public.voyages_id_seq" not in result:
        raise ValueError("Voyage identity sequence missing")
    return """DO $$ BEGIN
    IF current_database() !~ '^rampway_codex_it_[0-9_]+$' THEN
        RAISE EXCEPTION 'An isolated rampway_codex_it_ database is required';
    END IF;
END $$;
""" + result


if __name__ == "__main__":
    root = Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=root / "db/RAMPWAY_261223_final.sql")
    parser.add_argument("--output", type=Path, default=root / "backend-fin/build/booking-it/schema.sql")
    args = parser.parse_args()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(extract_schema(args.source.read_text(encoding="utf-8")), encoding="utf-8")
    print(f"Schema written: {args.output}")
