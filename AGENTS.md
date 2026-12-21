## Codex project workflow

- Work only in the current project directory and current Git branch.
- Do not create project copies, temporary project workspaces, Git worktrees, full-project backups, or branches unless the user explicitly approves first.
- Preserve existing user changes. Inspect `git status` and the relevant diff before editing; make focused changes only.
- Use Git diff to track and report modifications. Do not commit or push without explicit user approval.
- Do not delete pre-existing copies or work products; report their paths and whether they contain changes.