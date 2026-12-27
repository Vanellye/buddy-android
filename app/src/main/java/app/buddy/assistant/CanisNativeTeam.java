package app.buddy.assistant;

import android.content.Context;\nimport java.util.concurrent.ConcurrentHashMap;\nimport java.util.Map;\nimport java.util.UUID;

/** JNI-backed CANIS team coordinator. All execution remains inside Buddy's Team/ChatHub lifecycle. */
final class CanisNativeTeam implements CanisBuddyTeamAdapter.CorePort {
    static { System.loadLibrary("canis_jni"); }

    private final ChatHub hub;
    private final long handle;\n    private final Map<String, String> activeRuns = new ConcurrentHashMap<>();\n    private final Map<String, String> memberRuns = new ConcurrentHashMap<>();
    private final CanisMemoryConsentStore memoryConsent;
    private final CanisNativeMemory memory = new CanisNativeMemory();
    private final boolean memoryReady;

    CanisNativeTeam(Context context, ChatHub hub) {
        if (context == null || hub == null) throw new IllegalArgumentException("context and Buddy hub required");
        this.hub = hub;
        memoryConsent = new CanisMemoryConsentStore(context);
        boolean ready = false;
        try {
            memory.open(context, new CanisKeystoreAeadProvider(), memoryConsent);
            ready = true;
        } catch (RuntimeException | LinkageError unavailable) {
            // Memory stays unavailable; team coordination can still operate without durable memory.
        }
        memoryReady = ready;
        handle = nativeCreate(this);
        if (handle == 0) {
            memory.close();
            throw new IllegalStateException("CANIS team coordinator unavailable");
        }
    }

    boolean begin(String conversationId, String task) {
        return handle != 0 && nativeBegin(handle, conversationId, task);
    }
    boolean challenge(String conversationId) { return handle != 0 && nativeChallenge(handle, conversationId); }
    boolean verify(String conversationId) { return handle != 0 && nativeVerify(handle, conversationId); }
    boolean synthesize(String conversationId) {
        if (handle == 0 || !nativeSynthesize(handle, conversationId)) return false;
        activeRuns.remove(conversationId);
        memberRuns.keySet().removeIf(k -> k.startsWith(conversationId + "|"));
        return true;
    }
    void clear(String conversationId) { if (handle != 0) nativeClear(handle, conversationId); }

    private static String memoryScope(String conversationId) { return "team:" + conversationId; }

    boolean memoryEnabled(String conversationId) {
        return memoryReady && memoryConsent.isGranted(memoryScope(conversationId));
    }

    boolean enableMemory(String conversationId) {
        return memoryReady && Build.VERSION.SDK_INT >= 23
                && memoryConsent.grantAfterConfirmation(memoryScope(conversationId), true);
    }

    boolean eraseMemory(String conversationId) {
        return memoryReady && memory.eraseAndRevokeScope(memoryScope(conversationId), memoryConsent);
    }
    void close() { if (handle != 0) nativeDestroy(handle); activeRuns.clear(); memberRuns.clear(); memory.close(); }

    // Called synchronously by the native TeamPort on the same thread that invoked the coordinator.
    String[] snapshot(String conversationId) {
        Sessions.Session parent = hub.sessions.find(conversationId);
        if (parent == null || parent.team == null || !parent.parent.isEmpty()) return null;
        String[] result = new String[1 + parent.team.members.size() * 4];
        result[0] = parent.team.structure;
        int at = 1;
        for (Team.Member m : parent.team.members) {
            result[at++] = m.id; result[at++] = m.name;
            result[at++] = m.agent; result[at++] = m.model;
        }
        return result;
    }

    boolean tellMember(String conversationId, String memberId, String prompt) {
        Sessions.Session parent = hub.sessions.find(conversationId);
        if (parent == null || parent.team == null || prompt == null || prompt.isEmpty()) return false;
        Team.Member member = parent.team.byId(memberId);
        return member != null && Team.tell(hub, parent, member, "CANIS", prompt, null) == null;
    }

    boolean tellLeader(String conversationId, String prompt) {
        Sessions.Session parent = hub.sessions.find(conversationId);
        if (parent == null || parent.running || prompt == null || prompt.isEmpty()) return false;
        hub.carryOn(parent, "[CANIS synthesis]", prompt);
        return true;
    }

    @Override public void onTeamSnapshot(String conversationId, String structure, String[] memberIds,
                                         String[] names, String[] backends, String[] models) { }
    @Override public void onMemberDispatched(String conversationId, String memberId, String runKey, String prompt) { }
    @Override public boolean onMemberCompleted(String conversationId, String memberId, String runKey,
                                               String outcome, String answer) {
        String canisRun = memberRuns.get(conversationId + "|" + memberId);
        if (handle == 0 || canisRun == null
                || !nativeRecordReport(handle, conversationId, memberId, canisRun, outcome, answer)) return false;
        String scope = memoryScope(conversationId);
        if (memoryReady && memoryConsent.isGranted(scope)) {
            String payload = "run_key=" + canisRun + "\noutcome=" + outcome + "\n" + answer;
            // Consent-gated, encrypted append only. Failure never falls back to plaintext.
            if (!memory.append(scope, conversationId, memberId, payload)) return false;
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
