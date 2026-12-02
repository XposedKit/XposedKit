module;

export module xposedkit:object;

namespace xposedkit::art::mirror {

export class Class;

export class Object {
public:
    Class* GetClass() {
        return *reinterpret_cast<Class**>(this);
    }
};

}  // namespace xposedkit::art::mirror