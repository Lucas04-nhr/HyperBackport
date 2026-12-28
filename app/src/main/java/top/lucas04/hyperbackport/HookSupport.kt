// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.app.Application
import android.content.Context
import android.util.Log
import android.util.TypedValue
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import kotlin.math.roundToInt

internal const val LOG_TAG = "HyperBackport"

/** Hooks [member]. When [hooker] throws, the framework calls the original method. */
internal fun XposedModule.intercept(member: Executable, id: String, hooker: (Chain) -> Any?) {
    hook(member).setExceptionMode(ExceptionMode.PROTECTIVE).setId("hyperbackport:$id").intercept { hooker(it) }
}

/** The same for a method that the runtime may have inlined into its callers. */
internal fun XposedModule.interceptInlined(member: Executable, id: String, hooker: (Chain) -> Any?) {
    runCatching { deoptimize(member) }
    intercept(member, id, hooker)
}

/** Runs [install] and logs the result. The troubleshooting page reads these lines, see HookLog.java. */
internal inline fun XposedModule.installHooks(name: String, install: () -> Unit) {
    val hook = "${Application.getProcessName()}: $name"
    runCatching(install)
        .onSuccess { log(Log.INFO, LOG_TAG, "$hook installed") }
        .onFailure { log(Log.WARN, LOG_TAG, "$hook failed", it) }
}

internal fun XposedModule.warn(message: String, error: Throwable) = log(Log.WARN, LOG_TAG, message, error)

internal fun findField(type: Class<*>, name: String): Field? =
    generateSequence<Class<*>>(type) { it.superclass }.firstNotNullOfOrNull {
        runCatching { it.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
    }

/** The first value that is not null, from the class of [target] upwards. */
internal fun readField(target: Any?, name: String): Any? {
    if (target == null) return null
    return generateSequence<Class<*>>(target.javaClass) { it.superclass }.firstNotNullOfOrNull {
        runCatching { it.getDeclaredField(name).apply { isAccessible = true }.get(target) }.getOrNull()
    }
}

internal fun findMethod(type: Class<*>, name: String, parameterCount: Int): Method? =
    type.methods.firstOrNull { it.name == name && it.parameterCount == parameterCount }

internal fun requireMethod(type: Class<*>, name: String, parameterCount: Int): Method =
    findMethod(type, name, parameterCount) ?: throw NoSuchMethodException("${type.name}.$name/$parameterCount")

/** Calls a public method by name. Returns null when it is missing or throws. */
internal fun invokeIfPresent(target: Any?, name: String, vararg args: Any?): Any? {
    if (target == null) return null
    return runCatching {
        // The class itself may not be public
        findMethod(target.javaClass, name, args.size)?.apply { isAccessible = true }?.invoke(target, *args)
    }.getOrNull()
}

internal fun systemProperty(key: String): String = runCatching {
    Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as? String
}.getOrNull().orEmpty().trim()

internal fun isHyperOs(): Boolean = systemProperty("ro.mi.os.version.code").isNotEmpty()

internal fun dp(context: Context, value: Float): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics).roundToInt()
