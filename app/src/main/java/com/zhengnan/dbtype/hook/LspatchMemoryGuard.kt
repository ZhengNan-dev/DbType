package com.zhengnan.dbtype.hook

import com.zhengnan.dbtype.ModuleRuntime
import com.zhengnan.dbtype.xposed.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 清理 LSPatch v1.2（SandHook::ElfImg）在进程启动阶段残留的 `r--s` 只读 `libart.so` 共享映射。
 *
 * 字节风控库 `libmetasec_ml.so` 会扫描 `/proc/self/maps` 并取首个 `/libart.so` 基址执行跳转，
 * 若 LSPatch 映射的 `r--s` 地址低于真实 linker `r--p`/`r-x` 映射且未及时 `munmap`，
 * 会在进程启动 4~5 秒后触发 `SIGSEGV (SEGV_ACCERR)`。
 */
internal object LspatchMemoryGuard {
    private val cleaned = AtomicBoolean(false)

    private data class MappingRange(
        val start: Long,
        val end: Long,
        val line: String
    ) {
        val size: Long get() = end - start
    }

    fun cleanupStaleLibartMappingsIfNeeded(processName: String) {
        if (!ModuleRuntime.isEmbeddedMode) return
        if (!cleaned.compareAndSet(false, true)) return

        runCatching {
            val mapsFile = File("/proc/self/maps")
            if (!mapsFile.canRead()) {
                Log.i("LspatchMemoryGuard: /proc/self/maps unreadable in $processName")
                return
            }

            var hasRealExecutableLibart = false
            val staleRanges = ArrayList<MappingRange>()

            mapsFile.useLines { lines ->
                lines.forEach { rawLine ->
                    val tokens = rawLine.trim().split(Regex("\\s+"), limit = 6)
                    if (tokens.size < 6) return@forEach
                    val addrPart = tokens[0]
                    val perms = tokens[1]
                    val offset = tokens[2]
                    val path = tokens[5]
                    if (!path.endsWith("/libart.so")) return@forEach

                    if (perms.startsWith("r-x")) {
                        hasRealExecutableLibart = true
                    } else if (perms == "r--s" && offset == "00000000") {
                        val dashIdx = addrPart.indexOf('-')
                        if (dashIdx > 0) {
                            val start = addrPart.substring(0, dashIdx).toLongOrNull(16)
                            val end = addrPart.substring(dashIdx + 1).toLongOrNull(16)
                            if (start != null && end != null && end > start) {
                                staleRanges.add(MappingRange(start, end, rawLine))
                            }
                        }
                    }
                }
            }

            if (!hasRealExecutableLibart) {
                Log.i("LspatchMemoryGuard: no executable libart.so mapping found in $processName, skip")
                return
            }
            if (staleRanges.isEmpty()) {
                Log.i("LspatchMemoryGuard: no stale r--s libart.so mapping in $processName")
                return
            }

            staleRanges.forEach { range ->
                val ok = invokeMunmap(range.start, range.size)
                val startHex = java.lang.Long.toHexString(range.start)
                val endHex = java.lang.Long.toHexString(range.end)
                if (ok) {
                    Log.i(
                        "LspatchMemoryGuard: unmapped stale r--s libart.so in $processName: " +
                            "0x$startHex-0x$endHex (${range.size} bytes)"
                    )
                } else {
                    Log.e(
                        "LspatchMemoryGuard: failed to unmap stale r--s libart.so in $processName: " +
                            "0x$startHex-0x$endHex (${range.size} bytes)"
                    )
                }
            }
        }.onFailure {
            Log.e("LspatchMemoryGuard: exception in $processName")
            Log.e(it)
        }
    }

    private fun invokeMunmap(address: Long, byteCount: Long): Boolean {
        // 优先调用 android.system.Os.munmap(long, long)
        val osResult = runCatching {
            val osClass = Class.forName("android.system.Os")
            val munmap = osClass.getMethod(
                "munmap",
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType
            )
            munmap.invoke(null, address, byteCount)
            true
        }
        if (osResult.isSuccess) return true
        Log.i("LspatchMemoryGuard: Os.munmap failed (${osResult.exceptionOrNull()?.message}), trying Libcore.os")

        // 回退调用 libcore.io.Libcore.os.munmap(long, long)
        val libcoreResult = runCatching {
            val libcoreClass = Class.forName("libcore.io.Libcore")
            val osField = libcoreClass.getDeclaredField("os").apply { isAccessible = true }
            val osInstance = osField.get(null) ?: error("Libcore.os is null")
            val munmap = osInstance.javaClass.getMethod(
                "munmap",
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType
            )
            munmap.invoke(osInstance, address, byteCount)
            true
        }
        if (libcoreResult.isSuccess) return true
        libcoreResult.exceptionOrNull()?.let { Log.e(it) }
        return false
    }
}
