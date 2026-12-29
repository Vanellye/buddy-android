#include "canis/auth_transport.h"
namespace canis { namespace transport {
ReplayGuard::ReplayGuard(std::uint64_t skew):skew_ms_(skew){}
Validation ReplayGuard::accept(const Envelope& e,const AuthenticatedChannel& c,
 const std::string& local,std::uint64_t now) {
 if(!c.authenticated||c.peer_id.empty()||c.key_id.empty())return REJECT_UNAUTHENTICATED;
 if(e.sender_id!=c.peer_id||e.recipient_id!=local||local.empty())return REJECT_IDENTITY;
 if(e.session_id.empty()||e.session_id!=c.session_id)return REJECT_SESSION;
 if(e.version!=PROTOCOL_VERSION)return REJECT_VERSION;
 if(e.message_id.empty()||e.kind.empty()||e.sequence==0||e.payload.size()>MAX_PAYLOAD_BYTES)return REJECT_MALFORMED;
 if(e.expires_at_ms<e.created_at_ms)return REJECT_MALFORMED;
 if(now>e.expires_at_ms)return REJECT_EXPIRED;
 if(e.created_at_ms>now&&e.created_at_ms-now>skew_ms_)return REJECT_FUTURE;
 if(now>e.created_at_ms&&now-e.created_at_ms>skew_ms_+ (e.expires_at_ms-e.created_at_ms))return REJECT_EXPIRED;
 const std::string key=c.peer_id+"\n"+c.session_id+"\n"+c.key_id;
 State& s=peers_[key];
 if(e.sequence<=s.last_sequence)return REJECT_REPLAY;
 if(s.last_sequence!=0&&e.sequence!=s.last_sequence+1)return REJECT_SEQUENCE;
 s.last_sequence=e.sequence;
 return ACCEPT;
}
void ReplayGuard::revoke_peer(const std::string& peer){for(std::map<std::string,State>::iterator i=peers_.begin();i!=peers_.end();){if(i->first.compare(0,peer.size(),peer)==0)i=peers_.erase(i);else ++i;}}
void ReplayGuard::clear(){peers_.clear();}
} }
