module;

#include <jni.h>

export module xposedkit:well_known_types;

import :utils;

namespace xposedkit {

export struct WellKnownTypes final {
    WellKnownTypes() = delete;

    inline static jclass java_lang_Boolean;
    inline static jclass java_lang_Byte;
    inline static jclass java_lang_Char;
    inline static jclass java_lang_Double;
    inline static jclass java_lang_Float;
    inline static jclass java_lang_Int;
    inline static jclass java_lang_Long;
    inline static jclass java_lang_Short;
    inline static jclass java_lang_Void;
    inline static jclass java_lang_Class;
    inline static jclass java_lang_reflect_Executable;
    inline static jclass java_lang_reflect_Method;

    inline static jmethodID java_lang_Boolean_booleanValue;
    inline static jmethodID java_lang_Boolean_valueOf;
    inline static jmethodID java_lang_Byte_byteValue;
    inline static jmethodID java_lang_Byte_valueOf;
    inline static jmethodID java_lang_Char_charValue;
    inline static jmethodID java_lang_Char_valueOf;
    inline static jmethodID java_lang_Double_doubleValue;
    inline static jmethodID java_lang_Double_valueOf;
    inline static jmethodID java_lang_Float_floatValue;
    inline static jmethodID java_lang_Float_valueOf;
    inline static jmethodID java_lang_Int_intValue;
    inline static jmethodID java_lang_Int_valueOf;
    inline static jmethodID java_lang_Long_longValue;
    inline static jmethodID java_lang_Long_valueOf;
    inline static jmethodID java_lang_Short_shortValue;
    inline static jmethodID java_lang_Short_valueOf;
    inline static jmethodID java_lang_reflect_Executable_getDeclaringClass;
    inline static jmethodID java_lang_reflect_Executable_getParamTypes;
    inline static jmethodID java_lang_reflect_Method_getReturnType;

    static void Install(JNIEnv* env) {
        java_lang_Boolean = FindClass(env, "java/lang/Boolean");
        java_lang_Byte = FindClass(env, "java/lang/Byte");
        java_lang_Char = FindClass(env, "java/lang/Character");
        java_lang_Double = FindClass(env, "java/lang/Double");
        java_lang_Float = FindClass(env, "java/lang/Float");
        java_lang_Int = FindClass(env, "java/lang/Integer");
        java_lang_Long = FindClass(env, "java/lang/Long");
        java_lang_Short = FindClass(env, "java/lang/Short");
        java_lang_Void = FindClass(env, "java/lang/Void");
        java_lang_Class = FindClass(env, "java/lang/Class");
        java_lang_reflect_Executable = FindClass(
            env, GetSdkVersion() >= kSdkO ? "java/lang/reflect/Executable" : "java/lang/reflect/AbstractMethod"
        );
        java_lang_reflect_Method = FindClass(env, "java/lang/reflect/Method");

        java_lang_Boolean_booleanValue = FindMethod(env, java_lang_Boolean, "booleanValue", "()Z");
        java_lang_Boolean_valueOf = FindStaticMethod(env, java_lang_Boolean, "valueOf", "(Z)Ljava/lang/Boolean;");
        java_lang_Byte_byteValue = FindMethod(env, java_lang_Byte, "byteValue", "()B");
        java_lang_Byte_valueOf = FindStaticMethod(env, java_lang_Byte, "valueOf", "(B)Ljava/lang/Byte;");
        java_lang_Char_charValue = FindMethod(env, java_lang_Char, "charValue", "()C");
        java_lang_Char_valueOf = FindStaticMethod(env, java_lang_Char, "valueOf", "(C)Ljava/lang/Char;");
        java_lang_Double_doubleValue = FindMethod(env, java_lang_Double, "doubleValue", "()D");
        java_lang_Double_valueOf = FindStaticMethod(env, java_lang_Double, "valueOf", "(D)Ljava/lang/Double;");
        java_lang_Float_floatValue = FindMethod(env, java_lang_Float, "floatValue", "()F");
        java_lang_Float_valueOf = FindStaticMethod(env, java_lang_Float, "valueOf", "(F)Ljava/lang/Float;");
        java_lang_Int_intValue = FindMethod(env, java_lang_Int, "intValue", "()I");
        java_lang_Int_valueOf = FindStaticMethod(env, java_lang_Int, "valueOf", "(I)Ljava/lang/Integer;");
        java_lang_Long_longValue = FindMethod(env, java_lang_Long, "longValue", "()J");
        java_lang_Long_valueOf = FindStaticMethod(env, java_lang_Long, "valueOf", "(J)Ljava/lang/Long;");
        java_lang_Short_shortValue = FindMethod(env, java_lang_Short, "shortValue", "()S");
        java_lang_Short_valueOf = FindStaticMethod(env, java_lang_Short, "valueOf", "(S)Ljava/lang/Short;");
        java_lang_reflect_Executable_getDeclaringClass = FindMethod(
            env, java_lang_reflect_Executable,
            "getDeclaringClass", "()Ljava/lang/Class;"
        );
        java_lang_reflect_Executable_getParamTypes = FindMethod(
            env, java_lang_reflect_Executable,
            "getParameterTypes", "()[Ljava/lang/Class;"
        );
        java_lang_reflect_Method_getReturnType = FindMethod(
            env, java_lang_reflect_Method,
            "getReturnType", "()Ljava/lang/Class;"
        );
    }

    static void Uninstall(JNIEnv* env) {
        env->DeleteGlobalRef(java_lang_Boolean);
        env->DeleteGlobalRef(java_lang_Byte);
        env->DeleteGlobalRef(java_lang_Char);
        env->DeleteGlobalRef(java_lang_Double);
        env->DeleteGlobalRef(java_lang_Float);
        env->DeleteGlobalRef(java_lang_Int);
        env->DeleteGlobalRef(java_lang_Long);
        env->DeleteGlobalRef(java_lang_Short);
        env->DeleteGlobalRef(java_lang_Void);
        env->DeleteGlobalRef(java_lang_Class);
        env->DeleteGlobalRef(java_lang_reflect_Executable);
        env->DeleteGlobalRef(java_lang_reflect_Method);
    }

private:
    static jclass FindClass(JNIEnv* env, const char* name) {
        auto clazz = env->FindClass(name);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return nullptr;
        }

        return static_cast<jclass>(env->NewGlobalRef(clazz));
    }

    static jmethodID FindMethod(JNIEnv* env, jclass clazz, const char* name, const char* sig) {
        auto method = env->GetMethodID(clazz, name, sig);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return nullptr;
        }

        return method;
    }

    static jmethodID FindStaticMethod(JNIEnv* env, jclass clazz, const char* name, const char* sig) {
        auto method = env->GetStaticMethodID(clazz, name, sig);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return nullptr;
        }

        return method;
    }

    static jfieldID FindField(JNIEnv* env, jclass clazz, const char* name, const char* sig) {
        auto field = env->GetFieldID(clazz, name, sig);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return nullptr;
        }

        return field;
    }

    static jfieldID FindStaticField(JNIEnv* env, jclass clazz, const char* name, const char* sig) {
        auto field = env->GetStaticFieldID(clazz, name, sig);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return nullptr;
        }

        return field;
    }
};

}  // namespace xposedkit