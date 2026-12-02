module;

#include <jni.h>

#include <cstddef>
#include <stdexcept>

export module xposedkit:runtime;

import :heap;
import :sdk_version;
import :symbol_resolver;

namespace xposedkit::art {

export class Runtime {
private:
    inline static auto Current_ = SymbolResolver::Find<Runtime**>("_ZN3art7Runtime9instance_E");

    inline static size_t heap_offset_;

public:
    static void Initialize(JNIEnv* env) {
        JavaVM* vm;
        env->GetJavaVM(&vm);
        auto runtime = Current();
        if (!vm || !runtime) {
            throw std::runtime_error("Failed to get current runtime");
        }

        auto sdkVersion = GetAndroidSdkVersion();
        for (auto offset = 30; offset < 150; offset++) {
            if (*(reinterpret_cast<void**>(runtime) + offset) != vm) {
                continue;
            }

            auto pointerSize = sizeof(void*);
            if (sdkVersion >= kSdkUpsideDownCake) {
                heap_offset_ = (offset - 15) * pointerSize;
            } else if (sdkVersion >= kSdkTiramisu) {
                heap_offset_ = (offset - 14) * pointerSize;
            } else if (sdkVersion >= kSdkR) {
                heap_offset_ = (offset - 13) * pointerSize;
            } else if (sdkVersion >= kSdkQ) {
                heap_offset_ = (offset - 12) * pointerSize;
            } else if (sdkVersion >= kSdkOMr1) {
                heap_offset_ = (offset - 16) * pointerSize;
            } else {
                heap_offset_ = (offset - 15) * pointerSize;
            }

            return;
        }

        throw std::runtime_error("Failed to find heap offset");
    }

    inline static Runtime* Current() {
        if (!Current_) {
            return nullptr;
        }

        return *Current_;
    }

    gc::Heap* GetHeap() {
        if (!heap_offset_) {
            return nullptr;
        }

        return *reinterpret_cast<gc::Heap**>(reinterpret_cast<std::byte*>(this) + heap_offset_);
    }
};

}  // namespace xposedkit::art
