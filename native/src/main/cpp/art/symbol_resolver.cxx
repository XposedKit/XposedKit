module;

#include <xdl.h>
#include <string_view>

export module xposedkit:symbol_resolver;

namespace xposedkit::art {

export class SymbolResolver {
private:
    inline static void* handle = nullptr;

    static void EnsureInitialized() {
        if (handle) return;

        handle = xdl_open("libart.so", XDL_DEFAULT);
        if (!handle) {
            throw std::runtime_error("Failed to open libart.so");
        }
    }

public:
    template <typename T>
    static T Find(const std::string_view symbol) {
        EnsureInitialized();
        return reinterpret_cast<T>(xdl_sym(handle, symbol.data(), nullptr));
    }

    template <typename T>
    static T FindEx(const std::string_view symbol) {
        if (auto attr = Find<T>(symbol)) {
            return attr;
        }

        return reinterpret_cast<T>(xdl_dsym(handle, symbol.data(), nullptr));
    }
};

}  // namespace xposedkit::art