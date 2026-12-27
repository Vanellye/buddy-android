#include <jni.h>
#include <stdint.h>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <vector>
#include "canis/buddy_runtime.h"

namespace {
JavaVM* g_team_vm = 0;
std::mutex g_team_mutex;
class ScopedUtfChars {
public:
    ScopedUtfChars(JNIEnv* env, jstring value) : env_(env), value_(value),
            chars_(value ? env->GetStringUTFChars(value, 0) : 0) {}
    ~ScopedUtfChars() { if (chars_) env_->ReleaseStringUTFChars(value_, chars_); }
    bool valid() const { return chars_ != 0; }
    std::string str() const { return chars_ ? std::string(chars_) : std::string(); }
private:
    JNIEnv* env_;
    jstring value_;
    const char* chars_;
};
class JniTeamPort : public canis::buddy::TeamPort {
public:
    JniTeamPort(JNIEnv* env, jobject host) : host_(env->NewGlobalRef(host)) {
        jclass c=env->GetObjectClass(host);
        snapshot_=env->GetMethodID(c,"snapshot","(Ljava/lang/String;)[Ljava/lang/String;");
        tell_member_=env->GetMethodID(c,"tellMember","(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z");
        tell_leader_=env->GetMethodID(c,"tellLeader","(Ljava/lang/String;Ljava/lang/String;)Z");
        env->DeleteLocalRef(c);
    }
    ~JniTeamPort() {
        JNIEnv* e=0;
        if(g_team_vm && g_team_vm->GetEnv((void**)&e,JNI_VERSION_1_6)==JNI_OK && host_) e->DeleteGlobalRef(host_);
    }
    bool valid() const { return host_ && snapshot_ && tell_member_ && tell_leader_; }
    bool snapshot(const std::string& id, canis::buddy::Team* out) {
        if(!valid() || !out) return false;
        JNIEnv* e=env(); if(!e) return false;
        jstring jid=e->NewStringUTF(id.c_str());
        jobjectArray rows=(jobjectArray)e->CallObjectMethod(host_,snapshot_,jid);
        bool bad=e->ExceptionCheck(); if(bad)e->ExceptionClear();
        e->DeleteLocalRef(jid); if(!rows || bad) return false;
        jsize n=e->GetArrayLength(rows); if(n<1 || ((n-1)%4)!=0){e->DeleteLocalRef(rows);return false;}
        jstring structure=(jstring)e->GetObjectArrayElement(rows,0);
        out->conversation_id=id; out->structure=chars(e,structure); e->DeleteLocalRef(structure);
        for(jsize i=1;i<n;i+=4){
            canis::buddy::Agent a;
            jstring x=(jstring)e->GetObjectArrayElement(rows,i); a.member_id=chars(e,x);e->DeleteLocalRef(x);
            x=(jstring)e->GetObjectArrayElement(rows,i+1);a.name=chars(e,x);e->DeleteLocalRef(x);
            x=(jstring)e->GetObjectArrayElement(rows,i+2);a.backend=chars(e,x);e->DeleteLocalRef(x);
            x=(jstring)e->GetObjectArrayElement(rows,i+3);a.model=chars(e,x);e->DeleteLocalRef(x);
            if(a.member_id.empty()) { e->DeleteLocalRef(rows); return false; }
            out->members.push_back(a);
        }
        e->DeleteLocalRef(rows); return !out->members.empty();
    }
    bool tell_member(const std::string& id,const std::string& member,const std::string& prompt) {
        if(!valid())return false;JNIEnv*e=env();if(!e)return false;
        jstring a=e->NewStringUTF(id.c_str()),b=e->NewStringUTF(member.c_str()),c=e->NewStringUTF(prompt.c_str());
        jboolean ok=e->CallBooleanMethod(host_,tell_member_,a,b,c);bool bad=e->ExceptionCheck();if(bad)e->ExceptionClear();
        e->DeleteLocalRef(a);e->DeleteLocalRef(b);e->DeleteLocalRef(c);return ok==JNI_TRUE&&!bad;
    }
    bool tell_leader(const std::string& id,const std::string& prompt) {
        if(!valid())return false;JNIEnv*e=env();if(!e)return false;
        jstring a=e->NewStringUTF(id.c_str()),b=e->NewStringUTF(prompt.c_str());
        jboolean ok=e->CallBooleanMethod(host_,tell_leader_,a,b);bool bad=e->ExceptionCheck();if(bad)e->ExceptionClear();
        e->DeleteLocalRef(a);e->DeleteLocalRef(b);return ok==JNI_TRUE&&!bad;
    }
private:
    jobject host_; jmethodID snapshot_,tell_member_,tell_leader_;
    JNIEnv* env(){JNIEnv*e=0;return g_team_vm&&g_team_vm->GetEnv((void**)&e,JNI_VERSION_1_6)==JNI_OK?e:0;}
    static std::string chars(JNIEnv*e,jstring s){if(!s)return std::string();const char*c=e->GetStringUTFChars(s,0);if(!c)return std::string();std::string v(c);e->ReleaseStringUTFChars(s,c);return v;}
};
struct TeamHolder {
    std::unique_ptr<JniTeamPort> port;
    std::unique_ptr<canis::buddy::TeamCoordinator> coordinator;
};
std::map<jlong,std::shared_ptr<TeamHolder> > g_teams;
std::shared_ptr<TeamHolder> get_team(jlong h){std::lock_guard<std::mutex>l(g_team_mutex);std::map<jlong,std::shared_ptr<TeamHolder> >::iterator i=g_teams.find(h);return i==g_teams.end()?std::shared_ptr<TeamHolder>():i->second;}
}

extern "C" JNIEXPORT jlong JNICALL
Java_app_buddy_assistant_CanisNativeTeam_nativeCreate(JNIEnv*e,jclass,jobject host){
    if(!host)return 0;e->GetJavaVM(&g_team_vm);
    std::shared_ptr<TeamHolder> h(new TeamHolder());h->port.reset(new JniTeamPort(e,host));if(!h->port->valid())return 0;
    h->coordinator.reset(new canis::buddy::TeamCoordinator(h->port.get(),3));
    jlong key=(jlong)(intptr_t)h.get();std::lock_guard<std::mutex>l(g_team_mutex);g_teams[key]=h;return key;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_app_buddy_assistant_CanisNativeTeam_nativeBegin(JNIEnv* e,jclass,jlong h,jstring id,jstring task) {
    std::shared_ptr<TeamHolder> x=get_team(h);
    if(!x||!id||!task)return JNI_FALSE;
    ScopedUtfChars conversation(e,id), prompt(e,task);
    if(!conversation.valid()||!prompt.valid())return JNI_FALSE;
    return x->coordinator->begin(conversation.str(),prompt.str())?JNI_TRUE:JNI_FALSE;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_app_buddy_assistant_CanisNativeTeam_nativeRecordReport(JNIEnv* e,jclass,jlong h,jstring id,jstring member,jstring run,jstring outcome,jstring answer) {
    std::shared_ptr<TeamHolder> x=get_team(h);
    if(!x||!id||!member||!run||!outcome||!answer)return JNI_FALSE;
    ScopedUtfChars conversation(e,id), memberId(e,member), runKey(e,run), result(e,outcome), text(e,answer);
    if(!conversation.valid()||!memberId.valid()||!runKey.valid()||!result.valid()||!text.valid())return JNI_FALSE;
    std::string report=std::string("run_key=")+runKey.str()+"\\noutcome="+result.str()+"\\n"+text.str();
    return x->coordinator->record_report(conversation.str(),memberId.str(),report)?JNI_TRUE:JNI_FALSE;
}
#define CANIS_TEAM_ACTION(NAME, METHOD) \\
extern "C" JNIEXPORT jboolean JNICALL Java_app_buddy_assistant_CanisNativeTeam_##NAME(JNIEnv* e,jclass,jlong h,jstring id) { \\
    std::shared_ptr<TeamHolder> x=get_team(h); if(!x||!id)return JNI_FALSE; \\
    ScopedUtfChars conversation(e,id); if(!conversation.valid())return JNI_FALSE; \\
    return x->coordinator->METHOD(conversation.str())?JNI_TRUE:JNI_FALSE; \\
}
CANIS_TEAM_ACTION(nativeChallenge,challenge_peers)
CANIS_TEAM_ACTION(nativeVerify,request_verification)
CANIS_TEAM_ACTION(nativeSynthesize,synthesize_for_leader)
extern "C" JNIEXPORT void JNICALL Java_app_buddy_assistant_CanisNativeTeam_nativeClear(JNIEnv* e,jclass,jlong h,jstring id) {
    std::shared_ptr<TeamHolder> x=get_team(h); if(!x||!id)return;
    ScopedUtfChars conversation(e,id); if(!conversation.valid())return;
    x->coordinator->clear(conversation.str());
}
extern "C" JNIEXPORT void JNICALL Java_app_buddy_assistant_CanisNativeTeam_nativeDestroy(JNIEnv*,jclass,jlong h){std::lock_guard<std::mutex>l(g_team_mutex);g_teams.erase(h);}
