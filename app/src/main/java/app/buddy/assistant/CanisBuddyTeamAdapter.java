package app.buddy.assistant;

import android.content.Context;

/**
 * Narrow observation/dispatch seam between Buddy's existing team runtime and CANIS.
 * Buddy retains ownership of sessions, runners, approvals, stop/resume and user-facing messages.
 */
final class CanisBuddyTeamAdapter {
    interface CorePort {
        /** Return true only after the native coordinator has accepted the idempotent completion event. */
        boolean onMemberCompleted(String conversationId, String memberId, String runKey,
                                  String outcome, String answer);
    }

    private static volatile CanisBuddyTeamAdapter installed;
    private final CorePort core;

    private CanisBuddyTeamAdapter(Context context, CorePort core) {
        if (core == null) throw new IllegalArgumentException("CANIS core port required");
        this.core = core;
        // Runtime dedupe only: durable replay requires the coordinator state and event journal to be restored together.
    }

    static void install(Context context, CorePort core) {
        if (context == null || core == null) throw new IllegalArgumentException("context and core required");
        installed = new CanisBuddyTeamAdapter(context, core);
    }

    static void uninstall() { installed = null; }

    static boolean beginIfInstalled(String conversationId, String task) {
        CanisBuddyTeamAdapter a = installed;
        return a != null && a.core instanceof CanisNativeTeam
                && ((CanisNativeTeam) a.core).begin(conversationId, task);
    }
    static boolean challengeIfInstalled(String conversationId) {
        CanisBuddyTeamAdapter a = installed;
        return a != null && a.core instanceof CanisNativeTeam
                && ((CanisNativeTeam) a.core).challenge(conversationId);
    }
    static boolean verifyIfInstalled(String conversationId) {
        CanisBuddyTeamAdapter a = installed;
        return a != null && a.core instanceof CanisNativeTeam
                && ((CanisNativeTeam) a.core).verify(conversationId);
    }
    static boolean synthesizeIfInstalled(String conversationId) {
        CanisBuddyTeamAdapter a = installed;
        return a != null && a.core instanceof CanisNativeTeam
                && ((CanisNativeTeam) a.core).synthesize(conversationId);
    }
    static boolean memoryEnabledIfInstalled(String conversationId) {
        CanisBuddyTeamAdapter a = installed;
        return a != null && a.core instanceof CanisNativeTeam
                && ((CanisNativeTeam) a.core).memoryEnabled(conversationId);
    }
    static boolean enableMemoryIfInstalled(String conversationId) {
        CanisBuddyTeamAdapter a = installed;
        return a != null && a.core instanceof CanisNativeTeam
                && ((CanisNativeTeam) a.core).enableMemory(conversationId);
    }
    static boolean eraseMemoryIfInstalled(String conversationId) {
        CanisBuddyTeamAdapter a = installed;
        return a != null && a.core instanceof CanisNativeTeam
                && ((CanisNativeTeam) a.core).eraseMemory(conversationId);
    }
    static boolean memoryErasePendingIfInstalled(String conversationId) {
        CanisBuddyTeamAdapter a = installed;
        return a != null && a.core instanceof CanisNativeTeam
                && ((CanisNativeTeam) a.core).memoryErasePending(conversationId);
    }
    static boolean deviceSelfTestIfInstalled() {
        CanisBuddyTeamAdapter a = installed;
        return a != null && a.core instanceof CanisNativeTeam
                && ((CanisNativeTeam) a.core).runDeviceSelfTest();
    }
    static void completedIfInstalled(ChatHub hub, Sessions.Session memberSession) {
        CanisBuddyTeamAdapter a = installed;
        if (a != null) a.memberCompleted(hub, memberSession);
    }

    static void clearIfInstalled(String conversationId) {
        CanisBuddyTeamAdapter a = installed;
        if (a != null && a.core instanceof CanisNativeTeam) ((CanisNativeTeam) a.core).clear(conversationId);
    }

    private void memberCompleted(ChatHub hub, Sessions.Session s) {
        if (hub == null || s == null || s.parent.isEmpty() || s.member.isEmpty()
                || s.runKey == null || s.runKey.isEmpty()) return;
        Sessions.Session parent = hub.sessions.find(s.parent);
        if (parent == null || parent.team == null) return;
        String outcome = parent.team.byId(s.member) == null ? "removed"
                : s.outcome == null ? "completed" : s.outcome;
        String answer = "removed".equals(outcome) || "stopped".equals(outcome) ? "" : lastAnswer(s);
        // CanisNativeTeam accepts this only when the member was dispatched for the active explicit CANIS run.
        core.onMemberCompleted(s.parent, s.member, s.runKey, outcome, answer);
    }

    private static String lastAnswer(Sessions.Session s) {
        synchronized (s.messages) {
            int from = Math.min(s.toldAt, s.messages.size());
            if (from < 0) {
                from = s.messages.size() - 1;
                while (from > 0 && s.messages.get(from).kind != Kind.USER) from--;
            }
            for (int i = s.messages.size() - 1; i > from; i--) {
                Sessions.Msg m = s.messages.get(i);
                if (m.kind == Kind.BUDDY && m.text != null) return m.text;
            }
        }
        return "";
    }
}
