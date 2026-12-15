package cc.meteormc.xposedkit.param

/**
 * 承载 system server 启动时的信息
 *
 * @property classLoader 系统服务的 [ClassLoader]
 */
data class SystemServerStartingParam(
    val classLoader: ClassLoader
)
