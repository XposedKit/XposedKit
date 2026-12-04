module;

#include <jni.h>

export module xposedkit:java_primitive;

import :well_known_types;

namespace xposedkit {

enum class PrimitiveType {
    Object,
    Boolean,
    Byte,
    Char,
    Short,
    Int,
    Long,
    Float,
    Double,
    Void,
};

auto GetPrimitiveType(JNIEnv* env, jclass clazz) {
    using enum PrimitiveType;
    if (env->IsSameObject(clazz, WellKnownTypes::java_lang_Boolean))
        return Boolean;

    if (env->IsSameObject(clazz, WellKnownTypes::java_lang_Byte))
        return Byte;

    if (env->IsSameObject(clazz, WellKnownTypes::java_lang_Char))
        return Char;

    if (env->IsSameObject(clazz, WellKnownTypes::java_lang_Short))
        return Short;

    if (env->IsSameObject(clazz, WellKnownTypes::java_lang_Int))
        return Int;

    if (env->IsSameObject(clazz, WellKnownTypes::java_lang_Long))
        return Long;

    if (env->IsSameObject(clazz, WellKnownTypes::java_lang_Float))
        return Float;

    if (env->IsSameObject(clazz, WellKnownTypes::java_lang_Double))
        return Double;

    if (env->IsSameObject(clazz, WellKnownTypes::java_lang_Void))
        return Void;

    return Object;
}

jobject FromPrimitiveType(JNIEnv* env, PrimitiveType type, jvalue value) {
    using enum PrimitiveType;
    switch (type) {
        case Object:
            return value.l;
        case Boolean:
            return env->CallStaticObjectMethod(WellKnownTypes::java_lang_Boolean, WellKnownTypes::java_lang_Boolean_valueOf, value.z);
        case Byte:
            return env->CallStaticObjectMethod(WellKnownTypes::java_lang_Byte, WellKnownTypes::java_lang_Byte_valueOf, value.b);
        case Char:
            return env->CallStaticObjectMethod(WellKnownTypes::java_lang_Char, WellKnownTypes::java_lang_Char_valueOf, value.c);
        case Short:
            return env->CallStaticObjectMethod(WellKnownTypes::java_lang_Short, WellKnownTypes::java_lang_Short_valueOf, value.s);
        case Int:
            return env->CallStaticObjectMethod(WellKnownTypes::java_lang_Int, WellKnownTypes::java_lang_Int_valueOf, value.i);
        case Long:
            return env->CallStaticObjectMethod(WellKnownTypes::java_lang_Long, WellKnownTypes::java_lang_Long_valueOf, value.j);
        case Float:
            return env->CallStaticObjectMethod(WellKnownTypes::java_lang_Float, WellKnownTypes::java_lang_Float_valueOf, value.f);
        case Double:
            return env->CallStaticObjectMethod(WellKnownTypes::java_lang_Double, WellKnownTypes::java_lang_Double_valueOf, value.d);
        case Void:
            return nullptr;
    }

    return nullptr;
}

jobject FromPrimitiveType(JNIEnv* env, jclass clazz, jvalue value) {
    return FromPrimitiveType(env, GetPrimitiveType(env, clazz), value);
}

jvalue ToPrimitiveType(JNIEnv* env, PrimitiveType type, jobject value) {
    jvalue jv{};
    using enum PrimitiveType;
    switch (type) {
        case Object:
            jv.l = value;
            break;
        case Boolean:
            jv.z = env->CallBooleanMethod(value, WellKnownTypes::java_lang_Boolean_booleanValue);
            break;
        case Byte:
            jv.b = env->CallByteMethod(value, WellKnownTypes::java_lang_Byte_byteValue);
            break;
        case Char:
            jv.c = env->CallCharMethod(value, WellKnownTypes::java_lang_Char_charValue);
            break;
        case Short:
            jv.s = env->CallShortMethod(value, WellKnownTypes::java_lang_Short_shortValue);
            break;
        case Int:
            jv.i = env->CallIntMethod(value, WellKnownTypes::java_lang_Int_intValue);
            break;
        case Long:
            jv.j = env->CallLongMethod(value, WellKnownTypes::java_lang_Long_longValue);
            break;
        case Float:
            jv.f = env->CallFloatMethod(value, WellKnownTypes::java_lang_Float_floatValue);
            break;
        case Double:
            jv.d = env->CallDoubleMethod(value, WellKnownTypes::java_lang_Double_doubleValue);
            break;
        case Void:
            break;
    }

    return jv;
}

jvalue ToPrimitiveType(JNIEnv* env, jclass clazz, jobject value) {
    return ToPrimitiveType(env, GetPrimitiveType(env, clazz), value);
}

}  // namespace xposedkit