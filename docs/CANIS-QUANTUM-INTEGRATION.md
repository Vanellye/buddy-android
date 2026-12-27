# CANIS quantum and bidirectional signal integration

## Implemented

Buddy's native CANIS core now compiles a small entropy interface alongside the team coordinator and encrypted-memory module.

- `SystemEntropySource` reads from the operating system CSPRNG device and labels the result as OS entropy.
- `VerifiedQuantumEntropySource` accepts a vendor/device adapter only when it returns the exact requested byte count, a provider identity and attestation material that a configured verifier accepts.
- Failed or unverifiable quantum reads fail closed. They are not silently relabeled as quantum entropy.
- Key-material suitability rejects software-test samples and requires an attested OS or quantum source.
- Native tests exercise successful and rejected quantum attestations.

## Hardware boundary

This is a quantum-ready integration contract, not a claim that Buddy already has a physical quantum random-number generator connected. A device-specific adapter and a cryptographic attestation verifier must be supplied for the actual hardware/provider. No quantum-computing, entanglement, faster-than-light communication or remote quantum access is implied.

## Bidirectional / interstellar design direction

The phrase “interstellar flip” is treated as an engineering goal for reversible, bidirectional, multi-domain operation:

1. Preserve message identity, sequence and provenance across transport boundaries.
2. Permit offline local execution and delayed synchronization without silently replaying actions.
3. Separate signal acquisition, entropy provenance, inference, memory and authorization.
4. Keep provider adapters replaceable; a provider cannot grant itself trust or permissions.
5. Grow through tested adapters and bounded interfaces rather than claiming unsupported hardware capabilities.

The current Buddy bridge is process-local. Cross-process authenticated transport, crash recovery, a production quantum provider and physical-device validation remain separate gates.
