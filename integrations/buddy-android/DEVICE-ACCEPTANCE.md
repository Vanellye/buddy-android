# CANIS Buddy device acceptance plan

This checklist is intentionally separate from host CTest. A successful host test or APK build does not establish Android Keystore behavior or phone lifecycle behavior.

## Device and build prerequisites

- Install a CI-built Buddy GitHub-variant APK on the Galaxy Z Fold 7.
- Confirm the app opens and ordinary Buddy chat/team behavior is unchanged.
- Configure at least two signed-in team members. For offline tests, use local agents that are already installed and available without network access.
- Keep the Buddy approval setting at its normal user-selected value. Do not grant new Android permissions for this test.

## Acceptance matrix

| ID | Scenario | Procedure | Pass condition |
|---|---|---|---|
| D01 | Baseline team | Run an ordinary Buddy team task without CANIS. | Buddy dispatch, member reports, leader continuation and UI behave as before. |
| D02 | Explicit CANIS start | Open the leader's team panel, choose **Start CANIS review**, enter a bounded task and confirm. | Each idle member receives the proposal through Buddy's existing runner; no task is sent before confirmation. |
| D03 | Busy member isolation | Keep one member busy with an unrelated task, then start a CANIS review. | The busy member is not counted as a CANIS respondent and no hidden second task is queued to it. |
| D04 | Challenge phase | Wait for proposal reports, then tap **Challenge peers**. | Idle members receive challenge prompts; prior reports remain in the eventual synthesis. |
| D05 | Verification phase | Wait for challenge reports, then tap **Verify evidence**. | Verification prompts distinguish VERIFIED, REFUTED and UNVERIFIED; no unsupported verification is fabricated. |
| D06 | Synthesis | Tap **Synthesize for team leader** when the leader is idle. | Buddy accepts the synthesis through its normal leader send path; review state closes only after acceptance. |
| D07 | Offline execution | Assign every team member an explicit, downloaded, ready model from Buddy's **On this phone** provider; enable airplane mode and repeat D02-D06. | CANIS starts only when every member passes the local-model readiness check. Proposal, challenge, verification and synthesis complete without network access; no cloud provider is dispatched. |
| D08 | Default-deny memory | Run a review with shared memory disabled. | Reports are not appended to the CANIS durable journal. |
| D09 | Consent enable | Explicitly enable encrypted shared memory in the team panel and complete another review. | Only future review reports for that team are appended; journal payloads are not plaintext. |
| D10 | Keystore and journal self-test | In the team panel, run **Run CANIS device self-test**. | Synthetic checks pass for unique GCM IVs, AAD/ciphertext tamper rejection, scope isolation, key destruction, and encrypted journal persistence across native-store handle recreation; synthetic records are erased. |
| D11 | Revocation | Choose **Erase encrypted shared memory** and confirm. | Consent is revoked, the per-team key is destroyed, and that scope no longer decrypts. If erasure fails, consent remains blocked and the UI offers retry. |
| D12 | Incognito | Use an incognito conversation and inspect the team panel. | Durable-memory controls are unavailable and no incognito report is appended to durable memory. |
| D13 | Approval preservation | Have a member request a normal Buddy action that requires user approval; deny it. | The approval card and denial behavior remain Buddy-owned; CANIS cannot approve or execute the action. |
| D14 | Team removal | Start a review, then turn off or replace the team. | Active coordinator state is cleared and removed members are not treated as current respondents. |
| D15 | Process death/reboot | Kill Buddy during an active review, then reopen; repeat after a device reboot. | The in-memory coordinator and dispatch markers are lost. No stale completion is accepted, no member is silently re-dispatched, and the user must explicitly start a new review. Encrypted recovery is not implemented. |
| D16 | Run identity rotation | Start two sequential CANIS reviews in the same parent conversation and inspect member-session persistence. | Buddy persists a fresh UUID run_key at each run start; a completion from the earlier run is never attributed to the later run. |
| D17 | JNI report framing | Complete a synthetic member report containing multiple lines and inspect the coordinator report. | run_key, outcome and answer remain distinct newline-delimited fields; UTF strings are released on all normal/error exits. |

## Current implementation boundaries

- The C++ coordinator is process-local. It does not yet persist active proposal/challenge/verification state across process death.
- Encrypted durable memory is opt-in and stores only future CANIS report records. It does not currently restore the active coordinator state.
- Android Keystore hardware backing (TEE/StrongBox) must be measured on the actual device; the code does not assume StrongBox.
- The host CTest suite validates coordinator and memory-store contracts with fakes. It is not a substitute for D02-D15.
- Record the Android version, Buddy build SHA, device model, agent backends, network state and pass/fail evidence for each device test. Do not record secrets or approval payloads in the test report.


## Recovery design gate (not implemented)

Do not persist or replay active task state merely because encrypted memory is available. A future recovery implementation must:

1. Require a separate, explicit per-team recovery-consent choice; default deny.
2. Store coordinator snapshots and append-only transitions under the same per-team Keystore-backed encryption boundary, with versioned AAD binding the team scope, schema version, and record type.
3. Bind every snapshot to the persisted Buddy `run_key`, a team-membership/configuration digest, a monotonically increasing generation, and a bounded creation time.
4. Commit snapshots atomically (write temporary file, fsync, rename, fsync parent directory); reject partial tails, unknown schema versions, rollback generations, and mismatched team membership.
5. Restore only review evidence and phase metadata. Never automatically re-dispatch agent work after process death.
6. Require a user-visible **Review recovered state** action before any resumed phase. If any identity, integrity, consent, or membership check fails, abandon the review and require a fresh start.
7. Test kill/reboot at every transition boundary, including during snapshot write, before/after fsync, during consent revocation, and during team removal.

The existing process-local behavior remains the safe fallback until every recovery gate passes on-device.
