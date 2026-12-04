module;

#include <jni.h>

export module xposedkit:jni_vmdebug;

import :well_known_types;
import :symbol_resolver;

namespace xposedkit::art {

export class VMDebug {
private:
    inline static auto GetInstancesOfClasses_ = SymbolResolver::FindEx<jobjectArray (*)(JNIEnv*, jclass, jobjectArray, jboolean)>("_ZN3artL29VMDebug_getInstancesOfClassesEP7_JNIEnvP7_jclassP13_jobjectArrayh");

public:
    static jobjectArray GetInstancesOfClasses(JNIEnv* env, jobjectArray classes, jboolean assignable) {
        if (!GetInstancesOfClasses_) {
            auto elementClass = env->FindClass("[Ljava/lang/Object;");
            if (env->ExceptionCheck()) {
                return nullptr;
            }

            auto initialElement = env->NewObjectArray(
                0,
                WellKnownTypes::java_lang_Class,
                nullptr
            );
            if (env->ExceptionCheck()) {
                return nullptr;
            }

            return env->NewObjectArray(
                env->GetArrayLength(classes),
                elementClass,
                initialElement
            );
        }

        return GetInstancesOfClasses_(env, nullptr, classes, assignable);
    }
};

}  // namespace xposedkit::art