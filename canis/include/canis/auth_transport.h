#ifndef CANIS_AUTH_TRANSPORT_H
#define CANIS_AUTH_TRANSPORT_H
#include <cstddef>
#include <cstdint>
#include <map>
#include <string>
namespace canis { namespace transport {
static const std::uint32_t PROTOCOL_VERSION = 1;
static const std::size_t MAX_PAYLOAD_BYTES = 65536;
struct Envelope {
 std::uint32_t version;
 std::string session_id, message_id, sender_id, recipient_id, kind, payload;
 std::uint64_t sequence, created_at_ms, expires_at_ms;
 Envelope():version(PROTOCOL_VERSION),sequence(0),created_at_ms(0),expires_at_ms(0){}
};
// This context is supplied only after the host transport has authenticated the
// peer and bound the frame to the active channel. It is not a cryptographic verifier.
struct AuthenticatedChannel {
 bool authenticated;
 std::string peer_id, session_id, key_id;
 AuthenticatedChannel():authenticated(false){}
};
enum Validation { ACCEPT=0, REJECT_UNAUTHENTICATED, REJECT_IDENTITY,
 REJECT_SESSION, REJECT_VERSION, REJECT_MALFORMED, REJECT_EXPIRED,
 REJECT_FUTURE, REJECT_REPLAY, REJECT_SEQUENCE };
class ReplayGuard {
 public:
  explicit ReplayGuard(std::uint64_t max_clock_skew_ms=30000);
  Validation accept(const Envelope&,const AuthenticatedChannel&,
                    const std::string& local_recipient,std::uint64_t now_ms);
  void revoke_peer(const std::string& peer_id);
  void clear();
 private:
  struct State { std::uint64_t last_sequence; State():last_sequence(0){} };
  std::uint64_t skew_ms_;
  std::map<std::string,State> peers_;
};
} }
#endif
