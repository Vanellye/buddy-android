package app.buddy.assistant;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Narrow observation/dispatch seam between Buddy's existing team runtime and CANIS.
 * Buddy retains ownership of sessions, runners, approvals, stop/resume and user-facing messages.
 */
final class CanisBuddyTeamAdapter {
    interface CorePort {
        void onTeamSnapshot(String conversationId, String structure, String[] memberIds,
                            String[] names, String[] backends, String[] models);
        void onMemberDispatched(String conversationId, String memberId, String runKey, String prompt);
        /** Return true only after the native coordinator has accepted the idempotent completion event. */
        boolean onMemberCompleted(String conversationId, String memberId, String runKey,
                                  String outcome, String answer);
    }

    private static volatile CanisBuddyTeamAdapter installed;
    private final CorePort core;
    private final SharedPreferences ledger;

    private CanisBuddyTeamAdapter(Context context, CorePort core) {
        if (core == null) throw new IllegalArgumentException("CANIS core port required");
        this.core = core;
        this.ledger = context.getApplicationContext()
                .getSharedPreferences("canis_team_completion_v1", Context.MODE_PRIVATE);
    }

    static void install(Context context, CorePort core) {
        if (context == null || core == null) throw new IllegalArgumentException("context and core required");
        installed = new CanisBuddyTeamAdapter(context, core);
    }

    static void uninstall() { installed = null; }

    static void snapshotIfInstalled(ChatHub hub, Sessions.Session parent) {
        CanisBuddyTeamAdapter a = installed;
        if (a != null) a.snapshot(hub, parent);
    }

    static void completedIfInstalled(ChatHub hub, Sessions.Session memberSession) {
        CanisBuddyTeamAdapter a = installed;
        if (a != null) a.memberCompleted(hub, memberSession);
    }

    private void snapshot(ChatHub hub, Sessions.Session parent) {
        if (hub == null || parent == null || parent.team == null) return;
        List<Team.Member> members = parent.team.members;
        String[] ids = new String[members.size()], names = new String[members.size()];
        String[] backends = new String[members.size()], models = new String[members.size()];
        for (int i = 0; i < members.size(); i++) {
            Team.Member m = members.get(i);
            ids[i] = m.id; names[i] = m.name; backends[i] = m.agent; models[i] = m.model;
        }
        core.onTeamSnapshot(parent.id, parent.team.structure, ids, names, backends, models);
    }

    /** All work is routed through Buddy's existing Team.tell -> ChatHub.sendMember -> Helper path. */
    String tellMember(ChatHub hub, Sessions.Session parent, Team.Member member, String prompt) {
        if (hub == null || parent == null || member == null || prompt == null || prompt.isEmpty())
            return "Invalid CANIS member dispatch";
        String error = Team.tell(hub, parent, member, "CANIS", prompt, null);
        if (error == null) core.onMemberDispatched(parent.id, member.id, parent.runKey, prompt);
        return error;
    }

    private void memberCompleted(ChatHub hub, Sessions.Session s) {
        if (hub == null || s == null || s.parent.isEmpty() || s.member.isEmpty()
                || s.runKey == null || s.runKey.isEmpty()) return;
        Sessions.Session parent = hub.sessions.find(s.parent);
        if (parent == null || parent.team == null) return;
        String key = s.parent + "|" + s.member + "|" + s.runKey;
        if (ledger.getBoolean(key, false)) return;
        String outcome = s.outcome == null ? "completed" : s.outcome;
        String answer = lastAnswer(s);
        if (core.onMemberCompleted(s.parent, s.member, s.runKey, outcome, answer)) {
            // Commit only after the native coordinator confirms receipt; retry after a failed callback.
            ledger.edit().putBoolean(key, true).commit();
        }
    }

    private static String lastAnswer(Sessions.Session s) {
        synchronized (s.messages) {
            for (int i = s.messages.size() - 1; i >= 0; i--) {
                Sessions.Msg m = s.messages.get(i);
                if (m.kind == Kind.BUDDY && m.text != null) return m.text;
            }
        }
        return "";
    }
}
