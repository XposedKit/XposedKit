package cc.meteormc.xposedkit.util

import cc.meteormc.xposedkit.call
import cc.meteormc.xposedkit.hook.InvokeCallback
import cc.meteormc.xposedkit.hook.InvokeInfo
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * 创建实现多个接口的动态代理
 *
 * @param classLoader 用于定义类的 [ClassLoader]
 * @param interfaces 需要实现的接口
 * @param callback 接口回调
 */
fun createProxy(
    classLoader: ClassLoader,
    vararg interfaces: Class<*>,
    callback: InvokeCallback
): Any {
    return buildProxy(classLoader, interfaces) {
        callback(it)
    }
}

/**
 * 创建实现单个接口的动态代理
 *
 * 支持传入一个唯一的方法名来实现单方法接口 (SAM)，
 * 并且默认不会将 [Any] 方法传递给回调
 *
 * @param classLoader 用于定义类的 [ClassLoader]
 * @param ifc 需要实现的接口
 * @param methodName 可传入用于单方法接口的唯一方法名称
 * @param callback 接口回调
 */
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