#include "canis/buddy_runtime.h"
#include "canis/entropy.h"
#include <algorithm>
#include <cassert>
#include <string>
#include <vector>

using namespace canis::buddy;

class FakeQuantumDevice : public canis::entropy::QuantumDeviceAdapter {
public:
 bool read(std::size_t count,std::vector<unsigned char>* bytes,std::string* provider,std::string* attestation) {
  if(!bytes||!provider||!attestation)return false;
  bytes->assign(count,0x5a);*provider="test-qrng";*attestation="signed-fixture";return true;
 }
};
class FakeQuantumVerifier : public canis::entropy::QuantumAttestationVerifier {
 bool accept_;
public:
 explicit FakeQuantumVerifier(bool accept):accept_(accept){}
 bool verify(const std::string& provider,const std::vector<unsigned char>& bytes,const std::string& attestation) {
  return accept_&&provider=="test-qrng"&&!bytes.empty()&&attestation=="signed-fixture";
 }
};
class FakePort : public TeamPort {
public:
    Team team;
    bool fail_dispatch;
    std::vector<std::string> dispatched;
    std::string leader;
    FakePort() : fail_dispatch(false) {}
    bool snapshot(const std::string& id, Team* out) {
        if (!out || team.conversation_id != id) return false;
        *out = team;
        return true;
    }
    bool tell_member(const std::string&, const std::string& member, const std::string& prompt) {
        if (fail_dispatch) return false;
        dispatched.push_back(member + "\\n" + prompt);
        return true;
    }
    bool tell_leader(const std::string&, const std::string& prompt) {
        leader = prompt;
        return true;
    }
};

static std::size_t occurrences(const std::string& text, const std::string& needle) {
    std::size_t count = 0, at = 0;
    while ((at = text.find(needle, at)) != std::string::npos) {
        ++count;
        at += needle.size();
    }
    return count;
}

int main() {
    FakePort port;
    port.team.conversation_id = "chat-1";
    port.team.members.push_back(Agent{"m1", "Builder", "codex", "local"});
    port.team.members.push_back(Agent{"m2", "Checker", "opencode", "offline"});
    TeamCoordinator coordinator(&port, 3);

    assert(coordinator.begin("chat-1", "Design an offline bridge"));
    assert(port.dispatched.size() == 2);
    assert(!coordinator.begin("chat-1", "Duplicate start is rejected"));
    assert(!coordinator.record_report("chat-1", "unknown", "not a team member"));
    assert(coordinator.record_report("chat-1", "m1", "Proposal A evidence"));
    assert(coordinator.record_report("chat-1", "m1", "Proposal A evidence")); // idempotent retry
    assert(!coordinator.record_report("chat-1", "m1", std::string(65537, 'x'))); // per-report bound
    assert(coordinator.record_report("chat-1", "m2", "Proposal B test plan"));
    assert(coordinator.challenge_peers("chat-1"));
    assert(coordinator.record_report("chat-1", "m1", "Challenge A contradiction check"));
    assert(coordinator.record_report("chat-1", "m2", "Challenge B alternative"));
    assert(coordinator.request_verification("chat-1"));
    assert(coordinator.record_report("chat-1", "m1", "VERIFIED: test A passed"));
    assert(coordinator.record_report("chat-1", "m2", "UNVERIFIED: source unavailable"));
    assert(coordinator.synthesize_for_leader("chat-1"));
    assert(port.leader.find("Proposal A evidence") != std::string::npos);
    assert(port.leader.find("Challenge A contradiction check") != std::string::npos);
    assert(port.leader.find("VERIFIED: test A passed") != std::string::npos);
    assert(occurrences(port.leader, "Proposal A evidence") == 1);
    assert(!coordinator.challenge_peers("chat-1")); // synthesis closes the run

    // Failed dispatch must not leave a wedged run; retry can start cleanly.
    port.fail_dispatch = true;
    assert(!coordinator.begin("chat-1", "Retry after dispatch failure"));
    port.fail_dispatch = false;
    assert(coordinator.begin("chat-1", "Retry after dispatch failure"));
    coordinator.clear("chat-1");

    assert(!coordinator.begin("chat-1", std::string(8193, 'x')));
    assert(!coordinator.begin("missing", "No team snapshot"));
    canis::entropy::SystemEntropySource system_entropy;
    canis::entropy::Sample system_sample;
    assert(system_entropy.fill(32,&system_sample));
    assert(system_sample.source==canis::entropy::OS_CSPRNG);
    assert(canis::entropy::suitable_for_key_material(system_sample,32));
    FakeQuantumDevice quantum_device;
    FakeQuantumVerifier accept_quantum(true), reject_quantum(false);
    canis::entropy::VerifiedQuantumEntropySource quantum(&quantum_device,&accept_quantum);
    canis::entropy::VerifiedQuantumEntropySource rejected(&quantum_device,&reject_quantum);
    canis::entropy::Sample quantum_sample;
    assert(quantum.fill(32,&quantum_sample));
    assert(quantum_sample.source==canis::entropy::QUANTUM_HARDWARE);
    assert(canis::entropy::suitable_for_key_material(quantum_sample,32));
    assert(!rejected.fill(32,&quantum_sample));
    return 0;
}
