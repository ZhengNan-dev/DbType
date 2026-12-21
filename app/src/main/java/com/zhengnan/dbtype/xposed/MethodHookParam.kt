package com.zhengnan.dbtype.xposed

import java.lang.reflect.Method

private object StaticHookThisObject

class MethodHookParam internal constructor(
    val method: Method,
    thisObject: Any?,
    private val originalArgs: List<Any?>,
    result: Any? = null
) {
    val thisObject: Any = thisObject ?: StaticHookThisObject

    internal var changedArgs: Array<Any?>? = null
        private set

    operator fun get(index: Int): Any? {
        val changed = changedArgs
        return if (changed == null) originalArgs[index] else changed[index]
    }

    operator fun set(index: Int, value: Any?) {
        args[index] = value
    }

    val argumentCount: Int get() = changedArgs?.size ?: originalArgs.size

    fun argumentOrNull(index: Int): Any? = if (index in 0 until argumentCount) get(index) else null

    var args: Array<Any?>
        get() = changedArgs ?: originalArgs.toTypedArray().also { changedArgs = it }
        set(value) { changedArgs = value }

    var result: Any? = result
        set(value) {
            field = value
            resultWasSet = true
        }

    internal var resultWasSet: Boolean = false
}
