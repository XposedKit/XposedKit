package cc.meteormc.xposedkit.util

import sun.misc.Unsafe

/**
 * 一些内存相关的操作工具
 */
internal object UnsafeMemory {
    /**
     * Performs a volatile 8-bit write using 32-bit CAS operations.
     *
     * Emulates `Unsafe.putByteVolatile()` for runtimes where this
     * operation is unavailable. Concurrent modifications are handled through
     * a CAS retry loop.
     *
     * @param unsafe the Unsafe instance
     * @param base the target object
     * @param offset the byte offset
     * @param value the unsigned 8-bit value to write
     */
    fun putInt8Volatile(unsafe: Unsafe, base: Any?, offset: Long, value: UByte) {
        val alignedOffset = offset and -4L
        var oldValue: Int
        var newValue: Int
        do {
            oldValue = unsafe.getIntVolatile(base, alignedOffset)
            val bits = (offset - alignedOffset).toInt() * 8
            newValue = (oldValue and (0xFF shl bits).inv()) or (value.toInt() shl bits)
        } while (!unsafe.compareAndSwapInt(base, alignedOffset, oldValue, newValue))
    }

    /**
     * Performs a volatile 16-bit write using 32-bit CAS operations.
     *
     * Emulates `Unsafe.putShortVolatile()` for runtimes where this
     * operation is unavailable. Concurrent modifications are handled through
     * a CAS retry loop.
     *
     * @param unsafe the Unsafe instance
     * @param base the target object
     * @param offset the byte offset
     * @param value the unsigned 16-bit value to write
     */
    fun putInt16Volatile(unsafe: Unsafe, base: Any?, offset: Long, value: UShort) {
        val alignedOffset = offset and -4L
        var oldValue: Int
        var newValue: Int
        do {
            oldValue = unsafe.getIntVolatile(base, alignedOffset)
            val bits = (offset - alignedOffset).toInt() * 8
            newValue = (oldValue and (0xFFFF shl bits).inv()) or (value.toInt() shl bits)
        } while (!unsafe.compareAndSwapInt(base, alignedOffset, oldValue, newValue))
    }
}