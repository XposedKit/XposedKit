module;

#include <jni.h>

export module xposedkit:native_call;

import :symbol_resolver;
import :well_known_types;

namespace xposedkit::art {

export class NativeCall {
private:
    inline static auto ArrayCopy_ = SymbolResolver::FindEx<void (*)(JNIEnv*, jclass, jobject, jint, jobject, jint, jint)>("_ZN3artL16System_arraycopyEP7_JNIEnvP7_jclassP8_jobjectiS5_ii");

    inline static auto GetInstancesOfClasses_ = SymbolResolver::FindEx<jobjectArray (*)(JNIEnv*, jclass, jobjectArray, jboolean)>("_ZN3artL29VMDebug_getInstancesOfClassesEP7_JNIEnvP7_jclassP13_jobjectArrayh");

public:
    static void System_ArrayCopy(JNIEnv* env, jobject src, jint srcPos, jobject dest, jint destPos, jint length) {
        if (!ArrayCopy_) {
            return;
        }

        ArrayCopy_(env, nullptr, src, srcPos, dest, destPos, length);
    }

    static jobjectArray VMDebug_GetInstancesOfClasses(JNIEnv* env, jobjectArray classes, jboolean assignable) {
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

}