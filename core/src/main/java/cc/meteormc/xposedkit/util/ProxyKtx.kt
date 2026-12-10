package cc.meteormc.xposedkit.util

import cc.meteormc.xposedkit.call
import cc.meteormc.xposedkit.hook.InvokeCallback
import cc.meteormc.xposedkit.hook.InvokeInfo
import java.lang.reflect.Method
import java.lang.reflect.Proxy

fun createProxy(
    classLoader: ClassLoader,
    vararg interfaces: Class<*>,
    callback: InvokeCallback
): Any {
    return buildProxy(classLoader, interfaces) {
        callback(it)
    }
}

fun <T : Any> createProxy(
    classLoader: ClassLoader,
    ifc: Class<T>,
    methodName: String? = null,
    callback: InvokeCallback
): T {
    return buildProxy(classLoader, arrayOf(ifc)) {
        val method = it.member as Method
        if (method.declaringClass == Any::class.java) {
            it.result = method.call(it.instance, *it.args)
            return@buildProxy
        }

        if (methodName == null || method.name == methodName) {
            callback(it)
            return@buildProxy
        }

        throw IllegalStateException("Unexpected method ${method.declaringClass}->${method.name}! " +
                "The target may not be a single abstract method interface")
    }
}

private inline fun <T : Any> buildProxy(
    classLoader: ClassLoader,
    interfaces: Array<out Class<*>>,
    crossinline callback: (InvokeInfo) -> Unit
): T {
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        classLoader, interfaces
    ) { proxy, method, args ->
        val info = InvokeInfo(
            method, proxy,
            args ?: emptyArray(),
            null, null
        )
        callback(info)
        return@newProxyInstance info.result
    } as T
}