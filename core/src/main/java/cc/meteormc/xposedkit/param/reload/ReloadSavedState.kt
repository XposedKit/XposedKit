package cc.meteormc.xposedkit.param.reload

/**
 * 用于模块重载前后传递键值状态的类型化容器
 */
@Suppress("UNCHECKED_CAST")
class ReloadSavedState {
    companion object {
        /**
         * 创建一个带静态类型的键
         *
         * 注意值的类型不能由模块自身的 [ClassLoader] 加载，
         * 否则重载后仍然持有这些对象，会导致它们始终被强引用，从而无法被回收。
         * 函数内会检查 [T] 类型的合法性
         *
         * @param name 用于序列化映射的键名
         * @return 与 [T] 对应的键
         * @throws IllegalArgumentException 当 [T] 是由模块 [ClassLoader] 加载的类时抛出
         */
        inline fun <reified T> keyOf(name: String): Key<T> {
            if (T::class.java.classLoader == this.javaClass.classLoader) {
                throw IllegalArgumentException("ReloadSavedState value types must not be loaded by the module's class loader!")
            }

            return Key(name)
        }

        /**
         * 从快照恢复状态容器
         */
        fun fromMap(src: Map<String, Any?>): ReloadSavedState {
            val state = ReloadSavedState()
            state.map.putAll(src)
            return state
        }
    }

    private val map = HashMap<String, Any?>()

    /**
     * 获取当前状态的只读快照
     */
    fun asMap() = map.toMap()

    operator fun <T> contains(key: Key<T>) = map.containsKey(key.name)

    operator fun <T> get(key: Key<T>) = map[key.name] as T

    operator fun <T> set(key: Key<T>, value: T) {
        map[key.name] = value
    }

    class Key<T> @PublishedApi internal constructor(val name: String)
}