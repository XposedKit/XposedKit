package cc.meteormc.xposedkit

import android.app.AppComponentFactory
import android.app.Application
import cc.meteormc.xposedkit.annotation.ModuleRegister
import cc.meteormc.xposedkit.hook.HookHandle
import cc.meteormc.xposedkit.param.PackageLoadedParam
import cc.meteormc.xposedkit.param.ProcessLoadedParam
import cc.meteormc.xposedkit.param.ReloadingParam
import cc.meteormc.xposedkit.param.SystemServerStartingParam
import cc.meteormc.xposedkit.param.reload.ReloadInfo

/**
 * 模块的生命周期入口
 *
 * 模块入口类应当实现此接口并使用 [ModuleRegister] 注解注册
 */
interface XposedModule {
    /**
     * 当模块加载到初次目标进程时回调
     *
     * 热重新时会自动重放此回调，通常可以直接像往常一样初始化模块，
     * 也可以通过 [ProcessLoadedParam.reloadInfo] 来获取有关旧代码的内容
     *
     * @param param 关于当前进程的信息
     */
    fun onProcessLoaded(param: ProcessLoadedParam) {

    }

    /**
     * 当 [AppComponentFactory] 已就绪并准备创建 [Application] 时回调
     *
     * 对于每个包名，只会执行一次本回调。注意一个进程可能会加载多个包
     *
     * 在 `system_server` 进程中，第一个回调总是 [onSystemServerStarting]，
     * 所以 [PackageLoadedParam.isFirstPackage] 在这里永远为 `false`
     *
     * 热重新时会自动重放此回调，模块可以直接安装钩子，
     * XposedKit会自动管理新钩子的创建、替换和旧钩子的移除，
     * 如果模块需要更高级的自定义操作，也可以通过 [ReloadInfo.oldHookHandles] 来拿到原始的旧钩子句柄，
     * 然后使用 [HookHandle.replaceHook] 自行替换钩子
     *
     * @param param 关于目标包的信息
     */
    fun onPackageLoaded(param: PackageLoadedParam) {

    }

    /**
     * 当 `system_server` 进程准备好启动关键服务时回调
     *
     * @param param 关于 system server 的信息
     */
    fun onSystemServerStarting(param: SystemServerStartingParam) {

    }

    /**
     * 当模块即将重载时回调
     *
     * 模块需要在此处完成对旧代码的清理，比如：停止模块所拥有的所有线程，
     * 注销 native hooks 和可能的外部回调，释放 JNI 全局引用，并清除进程中存储的模块对象的强引用
     *
     * 仅当此回调返回 `true` 时，重载才会继续进行
     *
     * 新模块加载后，旧模块暂时保持强引用
     * 重写此方法以通过XposedInterface.HookHandle.replaceHook(XposedInterface.Hooker)自动替换旧钩子，
     * 删除不应存活的钩子，或执行特定于重新加载的初始化。默认实现仅取消所有旧钩子
     *
     * 所有流程完成后，框架会释放旧代码的所有引用。
     * [ClassLoader] 回收和 Native 库的卸载依赖于运行时，不能保证立即发生
     *
     * 框架不会调用 `UnregisterNatives`、`JNI_OnUnload`、`dlclose` 作为重载的一部分。
     * 如果旧的线程、回调、钩子或 JNI 全局引用仍在运行或被使用，模块就不应该提前清除所有旧的 Java 引用，
     * 否则由此引发的崩溃或未定义行为都是模块问题
     *
     * @param param 关于重载的信息
     * @return 是否允许继续重载
     */
    fun onReloading(param: ReloadingParam): Boolean {
        return false
    }
}