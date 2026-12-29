# CANIS authenticated transport and consent-controlled recovery

Status: architecture gate and implementation contract. This document does not claim that CANIS cross-process transport or crash recovery is implemented.

## Existing boundary

The Buddy MCP stdio bridge already supports user-approved device pairing and a persisted per-phone bearer key. The CANIS native TeamCoordinator remains process-local: its TeamPort dispatches through the host process and has no authenticated cross-process frame protocol. The encrypted memory store has a default-deny consent provider, per-scope key-provider abstraction, encrypted journal frames and key-destruction-before-compaction behavior. Those primitives are not yet a resumable coordinator checkpoint system.

## Authenticated transport contract

Implement transport as a separate adapter around TeamPort; do not put socket or provider logic inside TeamCoordinator.

Every frame must carry protocol version and negotiated capabilities; stable peer identity and pairing-key identifier; session and message identifiers; monotonic sequence number; creation and expiry bounds; message kind and bounded payload length; authenticated ciphertext and associated data covering all routing and sequencing fields.

Security requirements:
1. Pairing is explicit and approved by the phone owner. No implicit trust based on LAN, hostname or discovery.
2. Authenticate both endpoints. Use platform TLS with peer identity binding; where a native secure channel is required, use a reviewed AEAD implementation supplied by the platform/provider. Do not invent cryptographic primitives.
3. Derive or provision separate keys per peer and purpose. Never reuse entropy bytes directly as a session key; use a reviewed KDF and key lifecycle.
4. Reject unknown peers, revoked key IDs, expired frames, malformed lengths, invalid tags and non-monotonic/replayed sequence numbers before dispatch.
5. Keep authorization separate from authentication. A valid peer identity does not authorize phone actions, tool calls, memory access or consent changes.
6. Bound queues and payloads; apply back-pressure; make retries idempotent by message ID; never replay outward-facing actions after reconnect.
7. Preserve provenance and report delivery/acknowledgement states without treating transport receipt as task completion.

Acceptance tests: paired peer accepted; unknown peer rejected; wrong key and invalid tag rejected; tampered routing metadata rejected; replay and out-of-order frames rejected; expiry enforced; revocation takes effect; reconnect does not repeat a non-idempotent action; offline queue limits are enforced.

## Consent-controlled recovery contract

Recovery is opt-in per memory scope and per run. Default is no persistence of resumable task state.

A checkpoint may contain only the minimum coordinator state needed to resume: schema version, opaque run ID, team/member IDs, stage, round, sequence watermark, report digests/references, creation time and expiry. Do not persist raw screen contents, credentials, one-time codes, private keys or pending device actions.

Required lifecycle:
1. Ask for explicit, scoped recovery consent before creating a checkpoint; record consent version, scope and timestamp.
2. Encrypt checkpoint contents with a scope-specific key held by the platform key provider. Bind scope, schema version and sequence as AEAD associated data.
3. Write a new version to a temporary file, fsync it, atomically rename, then fsync the containing directory. Keep a bounded previous checkpoint only while consent remains valid.
4. On restart, validate schema, authentication tag, scope, expiry, sequence monotonicity and consent before presenting a resume option.
5. Require fresh user confirmation before resuming. Reconstruct only the coordinator state; never automatically replay tool calls, taps, messages, purchases, settings changes or other side effects.
6. On consent revocation, stop writes immediately, destroy the scope key, invalidate checkpoints and record a non-sensitive tombstone. If key destruction or invalidation cannot be confirmed, fail closed and do not offer resume.
7. Corrupt, stale, unknown-version or partially written checkpoints are quarantined and never partially replayed.

Acceptance tests: default-deny; consent scoped to one team does not unlock another; revoked consent blocks read/write; key loss blocks recovery; tampering fails authentication; interrupted write preserves the last valid checkpoint; expiry blocks resume; restart requires user confirmation; side-effecting actions are never replayed.

## Execution order

1. Finish target-architecture build of entropy.cpp in the Buddy Android JNI canis_core target and pass host plus Android NDK arm64-v8a tests.
2. Add a transport adapter and protocol parser with deterministic host tests; keep cryptographic operations behind reviewed platform interfaces.
3. Bind the adapter to the existing Buddy pairing identity without granting extra phone permissions.
4. Add consent-gated checkpoint storage using the existing JournalBackend, AeadKeyProvider and ConsentProvider contracts; introduce a separate checkpoint schema and migration/version tests.
5. Add restart/resume UI requiring explicit confirmation, then physical-device tests for revocation, process death and replay prevention.

## Non-goals

No claim of quantum computing, entanglement, faster-than-light communication, or physical quantum entropy is made. The quantum entropy interface remains a provider contract until a real device adapter and independently verifiable attestation implementation are supplied.
