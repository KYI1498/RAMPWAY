# V7.4 Git integration verification

## Baselines

- Frontend `origin/frontend` `a1d06740c8495fe118388617041fbc598e9fb9b9`
- Backend `origin/backend` `4d6e5f684c7d0b6f6f5f661cb256b6f81cf31aa3`
- Baseline assembly `611573155f186c0c94912794f01ca5c128282208`
- Integration `90d42b3e6ba4eff5624d3a220c93e31fd23849a5`
- Branch `codex/v74-integrated-20261220`

Frontend and backend were assembled from their respective branches without a forced merge. The 73 selected files match the earlier integration manifest. The existing integration folder's `application.yml` default DB changed after its recorded verification. The recorded version was reconstructed in the new clone and its SHA-256 verified. The existing file was left untouched. Always explicitly supply `DB_URL` for a safe target.

## Results

- Frontend build and 3 integration tests passed.
- Backend build and 118 tests in 29 suites passed. Four DB-dependent integration test classes were excluded.
- Browser login returned HTTP 200, administrator session returned HTTP 200, and the refreshed plan 99 screen displayed DRAFT, 16 input, 14 placed, 2 unplaced, 14 preview vehicles.
- The isolated database confirmed the same plan counts. No approval was invoked.
- The first login returned HTTP 403 because the test frontend port 5178 was absent from CORS origins. The isolated backend was restarted with only the two loopback 5178 origins allowed. The application source was unchanged for this environment adjustment.
- Test logs and database metadata are in `.codex-test`, excluded from Git. The isolated backend listens on 18094 and the frontend on 5178. The test launcher disables scheduled tasks, uses `ddl-auto=validate` and SQL initialization `never`.

The source database and prior integration directory were preserved. No push was performed.
