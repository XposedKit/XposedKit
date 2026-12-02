module;

#include <jni.h>

export module xposedkit:jni_env_ext;

import :symbol_resolver;

namespace xposedkit::art {

namespace mirror {
class Object;
}  // namespace mirror

export class JNIEnvExt {
private:
    inline static auto NewLocalRef_ = SymbolResolver::Find<jobject (*)(JNIEnvExt*, mirror::Object*)>("_ZN3art9JNIEnvExt11NewLocalRefEPNS_6mirror6ObjectE");

public:
    jobject NewLocalRef(mirror::Object* obj) {
        return NewLocalRef_(this, obj);
    }
};

}  // namespace xposedkit::art