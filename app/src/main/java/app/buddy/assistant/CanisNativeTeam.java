package app.buddy.assistant;

import android.content.Context;
import android.os.Build;

import app.buddy.assistant.canis.CanisKeystoreAeadProvider;
import app.buddy.assistant.canis.CanisMemoryConsentStore;
import app.buddy.assistant.canis.CanisNativeMemory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** JNI-backed CANIS coordinator; Buddy retains control of all agent execution and approvals. */
final class CanisNativeTeam implements CanisBuddyTeamAdapter.CorePort {
    static { System.loadLibrary("canis_jni"); }

    private final ChatHub hub;
    private final long handle;
    private final Map<String, String> activeRuns = new ConcurrentHashMap<>();
    private final Map<String, String> memberRuns = new ConcurrentHashMap<>();
    private final CanisMemoryConsentStore memoryConsent;
    private final CanisKeystoreAeadProvider keys = new CanisKeystoreAeadProvider();
    private final CanisNativeMemory memory = new CanisNativeMemory();
    private final boolean memoryReady;

    CanisNativeTeam(Context context, ChatHub hub) {
        if (context == null || hub == null) throw new IllegalArgumentException("context and Buddy hub required");
        this.hub = hub;
        memoryConsent = new CanisMemoryConsentStore(context);
        boolean ready = false;
        try {
            memory.open(context, keys, memoryConsent);
            ready = true;
        } catch (RuntimeException | LinkageError unavailable) {
            // Memory remains unavailable; team coordination can operate without durable memory.
        }
        memoryReady = ready;
        handle = nativeCreate(this);
        if (handle == 0) {
            memory.close();
            throw new IllegalStateException("CANIS team coordinator unavailable");
        }
    }

    // CANIS reviews are offline-first: every participant must resolve to a downloaded
    // and ready model from Buddy's local On this phone provider. Ordinary Buddy teams
    // remain free to use their separately configured providers.
    private boolean offlineTeamReady(String conversationId) {
        Sessions.Session parent = hub.sessions.find(conversationId);
        if (parent == null || parent.team == null || parent.team.members.isEmpty()) return false;
        for (Team.Member member : parent.team.members) {
            if (!OnPhone.ID.equals(member.agent)) return false;
            OnPhone.Model model = OnPhone.model(member.model);
            if (model == null || !OnPhone.downloaded(hub.app, model)
                    || !OnPhone.backendReady(hub.app, model)) return false;
        }
        return true;
    }

    boolean begin(String conversationId, String task) {
        if (handle == 0 || conversationId == null || task == null || task.trim().isEmpty()
                || activeRuns.containsKey(conversationId) || !offlineTeamReady(conversationId)) return false;
        String runKey = UUID.randomUUID().toString();
        activeRuns.put(conversationId, runKey);
        boolean started = nativeBegin(handle, conversationId, task.trim());
        if (!started) {
            activeRuns.remove(conversationId, runKey);
            removeMemberMappings(conversationId);
        }
        return started;
    }

    boolean challenge(String conversationId) {
        return handle != 0 && activeRuns.containsKey(conversationId)
                && nativeChallenge(handle, conversationId);
    }

    boolean verify(String conversationId) {
        return handle != 0 && activeRuns.containsKey(conversationId)
                && nativeVerify(handle, conversationId);
    }

    boolean synthesize(String conversationId) {
        if (handle == 0 || !nativeSynthesize(handle, conversationId)) return false;
        activeRuns.remove(conversationId);
        removeMemberMappings(conversationId);
        return true;
    }

    void clear(String conversationId) {
        if (handle != 0) nativeClear(handle, conversationId);
        activeRuns.remove(conversationId);
        removeMemberMappings(conversationId);
    }

    private void removeMemberMappings(String conversationId) {
        String prefix = conversationId + "|";
        for (String key : memberRuns.keySet()) if (key.startsWith(prefix)) memberRuns.remove(key);
    }

    private static String memoryScope(String conversationId) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(conversationId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder opaque = new StringBuilder("team:");
            for (byte b : digest) opaque.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
            return opaque.toString();
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 unavailable for CANIS scope", e);
        }
    }

    boolean memoryEnabled(String conversationId) {
        return memoryReady && memoryConsent.isGranted(memoryScope(conversationId));
    }

    boolean enableMemory(String conversationId) {
        return memoryReady && Build.VERSION.SDK_INT >= 23
                && memoryConsent.grantAfterConfirmation(memoryScope(conversationId), true);
    }

    boolean memoryErasePending(String conversationId) {
        return memoryConsent.isErasePending(memoryScope(conversationId));
    }

    boolean eraseMemory(String conversationId) {
        return memoryReady && memory.eraseAndRevokeScope(memoryScope(conversationId), memoryConsent);
    }
    boolean runDeviceSelfTest() {
        if (!memoryReady || Build.VERSION.SDK_INT < 23) return false;
        String keyScope = "selftest:key:" + UUID.randomUUID();
        String otherKeyScope = keyScope + ":other";
        String journalScope = "selftest:journal:" + UUID.randomUUID();
        byte[] aad = "canis-device-self-test-aad".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] plain = "synthetic-canary-only".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            byte[] first = keys.seal(keyScope, plain, aad);
            byte[] second = keys.seal(keyScope, plain, aad);
            if (first == null || second == null || first.length < 29 || second.length < 29) return false;
            boolean distinctIv = false;
            for (int i = 1; i <= 12; i++) if (first[i] != second[i]) distinctIv = true;
            if (!distinctIv || !java.util.Arrays.equals(plain, keys.open(keyScope, first, aad))) return false;
            if (keys.open(keyScope, first, "wrong-aad".getBytes(java.nio.charset.StandardCharsets.UTF_8)) != null) return false;
            byte[] tampered = first.clone();
            tampered[tampered.length - 1] ^= 1;
            if (keys.open(keyScope, tampered, aad) != null) return false;
            if (keys.open(otherKeyScope, first, aad) != null) return false;
            if (!keys.destroyScopeKey(keyScope) || keys.open(keyScope, first, aad) != null) return false;

            if (!memoryConsent.grantAfterConfirmation(journalScope, true)) return false;
            if (!memory.append(journalScope, "self-test", "diagnostic", "synthetic-journal-record")) return false;
            // A second native store handle verifies journal and Keystore persistence without interrupting the live store.
            CanisNativeMemory reopened = new CanisNativeMemory();
            String[] rows;
            try {
                reopened.open(hub.app, keys, memoryConsent);
                rows = reopened.readScope(journalScope);
            } finally {
                reopened.close();
            }
            if (rows == null || rows.length != 1) return false;
            if (!memory.eraseAndRevokeScope(journalScope, memoryConsent)) return false;
            return !memoryConsent.isGranted(journalScope)
                    && !memoryConsent.isErasePending(journalScope)
                    && !memory.append(journalScope, "self-test", "diagnostic", "must-be-denied");
        } catch (RuntimeException | LinkageError failure) {
            android.util.Log.w("CANIS", "Device self-test failed closed.", failure);
            return false;
        } finally {
            if (memoryConsent.isGranted(journalScope) || memoryConsent.isErasePending(journalScope)) {
                memory.eraseAndRevokeScope(journalScope, memoryConsent);
            }
            keys.destroyScopeKey(keyScope);
            keys.destroyScopeKey(otherKeyScope);
        }
    }



    void close() {
        if (handle != 0) nativeDestroy(handle);
        activeRuns.clear();
        memberRuns.clear();
        memory.close();
    }

    // Called synchronously by the native TeamPort on the Buddy main thread.
    String[] snapshot(String conversationId) {
        Sessions.Session parent = hub.sessions.find(conversationId);
        if (parent == null || parent.team == null || !parent.parent.isEmpty()) return null;
        String[] result = new String[1 + parent.team.members.size() * 4];
        result[0] = parent.team.structure;
        int at = 1;
        for (Team.Member member : parent.team.members) {
            result[at++] = member.id;
            result[at++] = member.name;
            result[at++] = member.agent;
            result[at++] = member.model;
        }
        return result;
    }

    boolean tellMember(String conversationId, String memberId, String prompt) {
        Sessions.Session parent = hub.sessions.find(conversationId);
        String runKey = activeRuns.get(conversationId);
        if (parent == null || parent.team == null || runKey == null || prompt == null || prompt.isEmpty()) return false;
        Team.Member member = parent.team.byId(memberId);
        if (member == null) return false;
        Sessions.Session existing = Team.session(hub, conversationId, memberId);
        // Do not count an unrelated in-flight member run as CANIS work or queue a hidden second task.
        if (existing != null && existing.running) return false;
        if (Team.tell(hub, parent, member, "CANIS", prompt, null) != null) return false;
        memberRuns.put(conversationId + "|" + memberId, runKey);
        return true;
    }

    boolean tellLeader(String conversationId, String prompt) {
        Sessions.Session parent = hub.sessions.find(conversationId);
        return parent != null && !parent.running && hub.carryOnCanis(parent, prompt);
    }

    @Override public boolean onMemberCompleted(String conversationId, String memberId, String ignoredRunKey,
                                               String outcome, String answer) {
        String eventKey = conversationId + "|" + memberId;
        String canisRun = memberRuns.get(eventKey);
        if (handle == 0 || canisRun == null
                || !nativeRecordReport(handle, conversationId, memberId, canisRun, outcome, answer)) return false;
        // Consume this stage's marker immediately; ordinary later member work cannot be misattributed as CANIS.
        memberRuns.remove(eventKey, canisRun);
        Sessions.Session parent = hub.sessions.find(conversationId);
        String scope = memoryScope(conversationId);
        if (memoryReady && parent != null && !parent.incognito && memoryConsent.isGranted(scope)) {
            String payload = "run_key=" + canisRun + "\noutcome=" + outcome + "\n" + answer;
            // Consent-gated encrypted append only; never fall back to plaintext.
            if (!memory.append(scope, conversationId, memberId, payload)) {
                android.util.Log.w("CANIS", "Encrypted memory append failed; no plaintext fallback was attempted.");
            }
        }
        return true;
    }

    private static native long nativeCreate(CanisNativeTeam host);
    private static native boolean nativeBegin(long handle, String conversationId, String task);
    private static native boolean nativeRecordReport(long handle, String conversationId, String memberId,
                                                       String runKey, String outcome, String answer);
    private static native boolean nativeChallenge(long handle, String conversationId);
    private static native boolean nativeVerify(long handle, String conversationId);
    private static native boolean nativeSynthesize(long handle, String conversationId);
    private static native void nativeClear(long handle, String conversationId);
    private static native void nativeDestroy(long handle);
}
