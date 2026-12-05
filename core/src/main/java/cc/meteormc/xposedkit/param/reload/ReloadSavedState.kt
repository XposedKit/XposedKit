package cc.meteormc.xposedkit.param.reload

@Suppress("UNCHECKED_CAST")
class ReloadSavedState {
    companion object {
        inline fun <reified T> keyOf(name: String): Key<T> {
            if (T::class.javaClass.classLoader == this.javaClass.classLoader) {
                throw IllegalArgumentException("ReloadSavedState value types must not be loaded by the module's class loader!")
            }

            return Key(name)
        }

        fun fromMap(src: Map<String, Any?>): ReloadSavedState {
            val state = ReloadSavedState()
            state.map.putAll(src)
            return state
        }
    }

    private val map = HashMap<String, Any?>()

    fun asMap() = map.toMap()

    operator fun <T> contains(key: Key<T>) = map.containsKey(key.name)

    operator fun <T> get(key: Key<T>) = map[key.name] as T

    operator fun <T> set(key: Key<T>, value: T) {
        map[key.name] = value
    }

    class Key<T> @PublishedApi internal constructor(val name: String)
}