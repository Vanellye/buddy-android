#include "canis/durable_memory.h"
#include <cassert>
#include <map>

using namespace canis::memory;

class FakeJournal : public JournalBackend {
public:
    std::vector<Bytes> frames;
    bool read_all(std::vector<Bytes>* out) { if (!out) return false; *out = frames; return true; }
    bool append(const Bytes& frame) { frames.push_back(frame); return true; }
    bool replace_all(const std::vector<Bytes>& next) { frames = next; return true; }
};

class FakeKeys : public AeadKeyProvider {
public:
    std::map<std::string, bool> destroyed;
    bool seal(const std::string& scope, const Bytes& plain, const Bytes& aad, Bytes* out) {
        if (!out || destroyed[scope]) return false;
        out->assign(aad.begin(), aad.end());
        out->insert(out->end(), plain.begin(), plain.end());
        return true;
    }
    bool open(const std::string& scope, const Bytes& cipher, const Bytes& aad, Bytes* out) {
        if (!out || destroyed[scope] || cipher.size() < aad.size()) return false;
        for (std::size_t i = 0; i < aad.size(); ++i) if (cipher[i] != aad[i]) return false;
        out->assign(cipher.begin() + aad.size(), cipher.end());
        return true;
    }
    bool destroy_scope_key(const std::string& scope) { destroyed[scope] = true; return true; }
};

class FakeConsent : public ConsentProvider {
public:
    std::map<std::string, bool> allow;
    bool granted(const std::string& scope) const {
        std::map<std::string, bool>::const_iterator i = allow.find(scope);
        return i != allow.end() && i->second;
    }
};

int main() {
    FakeJournal journal;
    FakeKeys keys;
    FakeConsent consent;
    EncryptedMemoryStore memory(&journal, &keys, &consent);

    assert(!memory.append("team-A", "chat", "agent", "secret")); // default deny
    consent.allow["team-A"] = true;
    consent.allow["team-B"] = true;
    assert(memory.append("team-A", "chat", "builder", "proposal"));
    assert(memory.append("team-B", "chat-2", "checker", "isolated"));

    std::vector<Record> records;
    assert(memory.read_scope("team-A", &records));
    assert(records.size() == 1 && records[0].payload == "proposal");
    consent.allow["team-A"] = false;
    assert(!memory.read_scope("team-A", &records) && records.empty());

    consent.allow["team-A"] = true;
    assert(memory.erase_scope("team-A") && keys.destroyed["team-A"]);
    assert(memory.read_scope("team-A", &records) && records.empty());
    assert(memory.read_scope("team-B", &records));
    assert(records.size() == 1 && records[0].payload == "isolated");
    consent.allow["team-A"] = false;
    assert(!memory.append("team-A", "chat", "agent", "denied"));
    return 0;
}
