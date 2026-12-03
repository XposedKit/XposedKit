module;

#include <jni.h>

export module xposedkit:thread;

import :object;
import :symbol_resolver;

namespace xposedkit::art {

export class Thread {
private:
#if defined(__i386__)
    using DecodeJObjectFn = void (*)();

    __attribute__((naked, noinline))
    static mirror::Object* CallDecodeJObjectForX86(DecodeJObjectFn fn, const Thread* self, jobject obj) {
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
    using DecodeJObjectFn = mirror::Object* (*)(Thread*, jobject);
#endif

    inline static auto CurrentFromGdb_ = SymbolResolver::Find<Thread* (*)()>("_ZN3art6Thread14CurrentFromGdbEv");

    // Android13及以下
    inline static auto DecodeJObject_ = SymbolResolver::Find<DecodeJObjectFn>("_ZNK3art6Thread13DecodeJObjectEP8_jobject");

    // Android13及以上
    inline static auto JniDecodeReferenceResult_ = SymbolResolver::Find<mirror::Object* (*)(jobject, Thread*)>("_ZN3art24JniDecodeReferenceResultEP8_jobjectPNS_6ThreadE");

public:
    inline static Thread* Current() {
        if (!CurrentFromGdb_) {
            return nullptr;
        }

        return CurrentFromGdb_();
    }

    mirror::Object* DecodeJObject(jobject obj) {
        if (DecodeJObject_) {
#if defined(__i386__)
            return CallDecodeJObjectForX86(DecodeJObject_, this, obj);
#else
            return DecodeJObject_(this, obj);
#endif
        }

        if (JniDecodeReferenceResult_) {
            return JniDecodeReferenceResult_(obj, this);
        }

        return nullptr;
    }
};

}  // namespace xposedkit::art
