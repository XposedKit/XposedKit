module;

#include <cstdint>

export module xposedkit:object;

namespace xposedkit::art::mirror {

export class Class;

export class Object {
public:
    Class* GetClass() {
        return reinterpret_cast<Class*>(static_cast<uintptr_t>(*reinterpret_cast<uint32_t*>(this)));
    }
};

}  // namespace xposedkit::art::mirror