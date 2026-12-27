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
| D07 | Offline execution | Enable airplane mode and repeat D02-D06 using only local agents. | The CANIS coordinator and local-agent path work without network access. Remote agents are expected to remain unavailable. |
| D08 | Default-deny memory | Run a review with shared memory disabled. | Reports are not appended to the CANIS durable journal. |
| D09 | Consent enable | Explicitly enable encrypted shared memory in the team panel and complete another review. | Only future review reports for that team are appended; journal payloads are not plaintext. |
| D10 | Keystore and journal self-test | In the team panel, run **Run CANIS device self-test**. | Synthetic checks pass for unique GCM IVs, AAD/ciphertext tamper rejection, scope isolation, key destruction, and encrypted journal persistence across native-store handle recreation; synthetic records are erased. |
| D11 | Revocation | Choose **Erase encrypted shared memory** and confirm. | Consent is revoked, the per-team key is destroyed, and that scope no longer decrypts. If erasure fails, consent remains blocked and the UI offers retry. |
| D12 | Incognito | Use an incognito conversation and inspect the team panel. | Durable-memory controls are unavailable and no incognito report is appended to durable memory. |
| D13 | Approval preservation | Have a member request a normal Buddy action that requires user approval; deny it. | The approval card and denial behavior remain Buddy-owned; CANIS cannot approve or execute the action. |
| D14 | Team removal | Start a review, then turn off or replace the team. | Active coordinator state is cleared and removed members are not treated as current respondents. |
| D15 | Process death/reboot | Kill Buddy during an active review, then reopen; repeat after a device reboot. | Current implementation is process-local: an unfinished review must fail closed rather than silently resume or misattribute stale completions. Full encrypted coordinator snapshot/replay is a separate not-yet-implemented gate. |

## Current implementation boundaries

- The C++ coordinator is process-local. It does not yet persist active proposal/challenge/verification state across process death.
- Encrypted durable memory is opt-in and stores only future CANIS report records. It does not currently restore the active coordinator state.
- Android Keystore hardware backing (TEE/StrongBox) must be measured on the actual device; the code does not assume StrongBox.
- The host CTest suite validates coordinator and memory-store contracts with fakes. It is not a substitute for D02-D15.
- Record the Android version, Buddy build SHA, device model, agent backends, network state and pass/fail evidence for each device test. Do not record secrets or approval payloads in the test report.
