#include "canis/auth_transport.h"
#include <cassert>
using namespace canis::transport;
int main(){
 ReplayGuard guard;
 AuthenticatedChannel channel;channel.authenticated=true;channel.peer_id="peer-A";channel.session_id="session-1";channel.key_id="pair-key-1";
 Envelope e;e.session_id="session-1";e.message_id="m-1";e.sender_id="peer-A";e.recipient_id="phone";e.kind="proposal";e.payload="safe";e.sequence=1;e.created_at_ms=1000;e.expires_at_ms=5000;
 assert(guard.accept(e,channel,"phone",2000)==ACCEPT);
 assert(guard.accept(e,channel,"phone",2000)==REJECT_REPLAY);
 e.sequence=3;e.message_id="m-3";assert(guard.accept(e,channel,"phone",2000)==REJECT_SEQUENCE);
 e.sequence=2;e.message_id="m-2";assert(guard.accept(e,channel,"phone",2000)==ACCEPT);
 e.sequence=3;e.message_id="m-3";assert(guard.accept(e,channel,"phone",2000)==ACCEPT);
 e.sequence=4;e.message_id="m-4";e.recipient_id="other";assert(guard.accept(e,channel,"phone",2000)==REJECT_IDENTITY);
 e.recipient_id="phone";e.sequence=4;e.version=2;assert(guard.accept(e,channel,"phone",2000)==REJECT_VERSION);
 e.version=PROTOCOL_VERSION;e.sequence=4;e.expires_at_ms=1500;assert(guard.accept(e,channel,"phone",2000)==REJECT_EXPIRED);
 e.expires_at_ms=5000;e.created_at_ms=40000;e.expires_at_ms=45000;assert(guard.accept(e,channel,"phone",2000)==REJECT_FUTURE);
 e.created_at_ms=1000;e.payload.assign(MAX_PAYLOAD_BYTES+1,'x');assert(guard.accept(e,channel,"phone",2000)==REJECT_MALFORMED);
 e.payload="ok";channel.authenticated=false;assert(guard.accept(e,channel,"phone",2000)==REJECT_UNAUTHENTICATED);
 channel.authenticated=true;channel.peer_id="peer-B";assert(guard.accept(e,channel,"phone",2000)==REJECT_IDENTITY);
 guard.revoke_peer("peer-A");return 0;
}
