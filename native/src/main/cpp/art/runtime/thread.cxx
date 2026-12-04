module;

#include <jni.h>

export module xposedkit:thread;

import :object;
import :symbol_resolver;
import :utils;

namespace xposedkit::art {

export class Thread {
private:
#if defined(__i386__)
    __attribute__((naked, noinline))
    static mirror::Object* CallDecodeJObjectForX86(void (*fn)(), const Thread* self, jobject obj) {
        asm volatile(R"(
            pushl   %ebp
            movl    %esp, %ebp
            pushl   %ebx
            pushl   %esi
            subl    $4, %esp
            movl    $0, -12(%ebp)
            pushl   16(%ebp)
            pushl   12(%ebp)
            leal    -12(%ebp), %eax
            pushl   %eax
            call    *8(%ebp)
            addl    $8, %esp
            movl    -12(%ebp), %eax
            addl    $4, %esp
            popl    %esi
            popl    %ebx
            popl    %ebp
            ret
        )");
    }
#else
    inline static mirror::Object* CallDecodeJObjectForX86(void (*fn)(), const Thread* self, jobject obj) {
        return nullptr;
    }
#endif

    using DecodeJObjectFn = mirror::Object* (*)(Thread*, jobject);

    inline static auto CurrentFromGdb_ = SymbolResolver::Find<Thread* (*)()>("_ZN3art6Thread14CurrentFromGdbEv");

    // Android13及以下
    inline static auto DecodeJObject_ = SymbolResolver::Find<DecodeJObjectFn>("_ZNK3art6Thread13DecodeJObjectEP8_jobject");

    // Android14及以上
    inline static auto DecodeGlobalJObject_ = SymbolResolver::Find<DecodeJObjectFn>("_ZNK3art6Thread19DecodeGlobalJObjectEP8_jobject");

public:
    inline static Thread* Current() {
        if (!CurrentFromGdb_) {
            return nullptr;
        }

        return CurrentFromGdb_();
    }

    mirror::Object* DecodeJObject(JNIEnv* env, jobject obj) {
        bool isGlobal = false;
        DecodeJObjectFn fn = nullptr;
        if (DecodeJObject_) {
            fn = DecodeJObject_;
        }

        if (DecodeGlobalJObject_) {
            isGlobal = true;
            fn = DecodeGlobalJObject_;
            obj = env->NewGlobalRef(obj);
            if (!obj) return nullptr;
        }

        if (!fn) {
            return nullptr;
        }

        mirror::Object* result = nullptr;
        if constexpr (kArch == Arch::kX86) {
            if (GetSdkVersion() >= kSdkO) {
                result = CallDecodeJObjectForX86(reinterpret_cast<void (*)()>(fn), this, obj);
            } else {
                result = fn(this, obj);
            }
        } else {
            result = fn(this, obj);
        }

        if (isGlobal) {
            env->DeleteGlobalRef(obj);
        }

        return result;
    }
};

}  // namespace xposedkit::art
