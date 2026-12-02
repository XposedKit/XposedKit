module;

export module xposedkit:heap;

import :object;
import :symbol_resolver;

namespace xposedkit::art::gc {

export class Heap {
private:
    using ObjectCallback = void(mirror::Object* obj, void* arg);

    // Android8及以下
    inline static auto VisitObjects_ = SymbolResolver::Find<void (*)(Heap*, ObjectCallback, void*)>("_ZN3art2gc4Heap12VisitObjectsEPFvPNS_6mirror6ObjectEPvES5_");

public:
    void VisitObjects(ObjectCallback callback, void* arg) {
        if (!VisitObjects_) {
            return;
        }

        VisitObjects_(this, callback, arg);
    }
};

}  // namespace xposedkit::art::gc
