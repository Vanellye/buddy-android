#include "canis/entropy.h"
#include <fstream>
#include <limits>
namespace canis { namespace entropy {
bool SystemEntropySource::fill(std::size_t count,Sample* out) {
 if(!out||count==0||count>1024*1024||count>static_cast<std::size_t>((std::numeric_limits<std::streamsize>::max)()))return false;
 std::ifstream source("/dev/urandom",std::ios::in|std::ios::binary);if(!source)return false;
 Sample sample;sample.source=OS_CSPRNG;sample.bytes.resize(count);sample.source_attested=false;
 source.read(reinterpret_cast<char*>(&sample.bytes[0]),static_cast<std::streamsize>(count));
 if(!source||static_cast<std::size_t>(source.gcount())!=count)return false;
 sample.source_attested=true;*out=sample;return true;
}
VerifiedQuantumEntropySource::VerifiedQuantumEntropySource(QuantumDeviceAdapter* d,QuantumAttestationVerifier* v):device_(d),verifier_(v){}
bool VerifiedQuantumEntropySource::fill(std::size_t count,Sample* out) {
 if(!out||!device_||!verifier_||count==0||count>1024*1024)return false;
 std::vector<unsigned char> bytes;std::string provider,attestation;
 if(!device_->read(count,&bytes,&provider,&attestation)||bytes.size()!=count||provider.empty()||attestation.empty()||!verifier_->verify(provider,bytes,attestation))return false;
 Sample sample;sample.source=QUANTUM_HARDWARE;sample.bytes.swap(bytes);sample.source_attested=true;*out=sample;return true;
}
bool suitable_for_key_material(const Sample& s,std::size_t required) {
 return required>0&&s.bytes.size()>=required&&s.source_attested&&(s.source==OS_CSPRNG||s.source==QUANTUM_HARDWARE);
}
} }
