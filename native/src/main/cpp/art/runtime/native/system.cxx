module;

#include <jni.h>

export module xposedkit:jni_system;

import :symbol_resolver;

namespace xposedkit::art {

export class System {
private:
    inline static auto ArrayCopy_ = SymbolResolver::FindEx<void (*)(JNIEnv*, jclass, jobject, jint, jobject, jint, jint)>("_ZN3artL16System_arraycopyEP7_JNIEnvP7_jclassP8_jobjectiS5_ii");

public:
    static void ArrayCopy(JNIEnv* env, jobject src, jint srcPos, jobject dest, jint destPos, jint length) {
        if (!ArrayCopy_) {
            return;
        }

        ArrayCopy_(env, nullptr, src, srcPos, dest, destPos, length);
    }
};

}
