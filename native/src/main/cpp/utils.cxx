module;

#include <sys/system_properties.h>

#include <array>
#include <string>

export module xposedkit:utils;

namespace xposedkit {

enum class [[maybe_unused]] Arch {
    kArm32,
    kArm64,
    kX86,
    kX86_64
};

#if defined(__arm__)
constexpr auto kArch = Arch::kArm32;
#elif defined(__aarch64__)
constexpr auto kArch = Arch::kArm64;
#elif defined(__i386__)
constexpr auto kArch = Arch::kX86;
#elif defined(__x86_64__)
constexpr auto kArch = Arch::kX86_64;
#else
static_assert(false, "Unknown architecture!");
#endif

constexpr int kSdkN = 24;
constexpr int kSdkNMr1 = 25;
constexpr int kSdkO = 26;
constexpr int kSdkOMr1 = 27;
constexpr int kSdkP = 28;
constexpr int kSdkQ = 29;
constexpr int kSdkR = 30;
constexpr int kSdkS = 31;
constexpr int kSdkSV2 = 32;
constexpr int kSdkTiramisu = 33;
constexpr int kSdkUpsideDownCake = 34;
constexpr int kSdkVanillaIceCream = 35;
constexpr int kSdkBaklava = 36;
constexpr int kSdkCinnamonBun = 37;

inline auto GetSdkVersion() {
    static auto version = [] {
        std::array<char, PROP_VALUE_MAX> prop_value{};
        __system_property_get("ro.build.version.sdk", prop_value.data());
        return std::stoi(prop_value.data());
    }();
    return version;
}

}  // namespace xposedkit