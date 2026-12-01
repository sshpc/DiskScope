package com.example.storageanalyzer.access

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Shizuku 支持（免 Root，通过 ADB 身份执行命令）。
 *
 * 说明：
 * - 通过 `dev.rikka.shizuku:provider` 里的 ContentProvider 拿到 binder，必须先由 Shizuku 或 Sui 授权。
 * - 创建子进程用的是 `Shizuku.newProcess`（13.1.0 之前是 public，之后转为 private，
 *   官方建议改用 UserService）。这里用反射调用以同时兼容两者；
 *   如果未来版本彻底移除，会优雅降级为「Shizuku 不可用」，不会崩溃。
 * - 之所以坚持用子进程而不是 UserService：UserService 走 Binder 传输，
 *   单次事务有 ~1MB 限制，扫描几万个目录很容易超限；子进程用管道流式读取没有这个约束。
 */
object ShizukuSupport {

    /** Shizuku 是否已安装并运行 */
    fun isAvailable(): Boolean = try {
        ShizukuReflect.shizukuClass != null && ShizukuReflect.pingBinder()
    } catch (t: Throwable) {
        false
    }

    /** binder 是否存活（Shizuku 服务被杀后会变 false） */
    fun isAlive(): Boolean = isAvailable()

    /** 是否已获得 Shizuku 授权 */
    fun hasPermission(): Boolean = try {
        if (!isAvailable()) {
            false
        } else {
            val preV11 = ShizukuReflect.isPreV11()
            if (preV11) false else ShizukuReflect.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }
    } catch (t: Throwable) {
        false
    }

    /** 请求授权（会弹出 Shizuku 的授权对话框） */
    fun requestPermission() {
        try {
            if (isAvailable() && !ShizukuReflect.isPreV11()) {
                ShizukuReflect.requestPermission(REQUEST_CODE)
            }
        } catch (t: Throwable) {
            // 忽略：用户可能拒绝或 Shizuku 已退出
        }
    }

    /** 当前 Shizuku 后端身份：0=Root，2000=Shell，-1=未知 */
    fun serverUid(): Int = try {
        if (isAvailable()) ShizukuReflect.getUid() else -1
    } catch (t: Throwable) {
        -1
    }

    /**
     * 用 Shizuku 创建的子进程启动一条 shell 会话。
     * 失败返回 null（未授权 / 版本不支持）。
     */
    fun newShellSession(): ShellSession? {
        return try {
            val process = ShizukuReflect.newProcess(
                arrayOf("/system/bin/sh"),
                null,
                null,
            ) ?: return null
            val uid = serverUid()
            val identity = if (uid == 0) "uid=0(root)" else "uid=$uid(shell)"
            val session = ShellSession(process, AccessLevel.SHIZUKU, identity)
            // 握手验证：确认能正常执行并读到输出
            val probe = execWithTimeout(session, "id", PROBE_TIMEOUT_MS)
            if (probe == null || !probe.contains("uid=")) {
                session.close()
                null
            } else {
                session
            }
        } catch (t: Throwable) {
            null
        }
    }

    private const val REQUEST_CODE = 4213
    private const val PROBE_TIMEOUT_MS = 8_000L
}

/**
 * 反射桥接 Shizuku API。
 *
 * 单独抽出来是为了：
 * 1. 不把 `rikka.shizuku` 的类型暴露到业务代码里（编译期依赖仍在，但只在运行时解析）；
 * 2. 版本差异只在这一处处理。
 */
private object ShizukuReflect {

    val shizukuClass: Class<*>? = try {
        Class.forName("rikka.shizuku.Shizuku")
    } catch (t: Throwable) {
        null
    }

    private fun call(name: String, vararg args: Any?): Any? {
        val cls = shizukuClass ?: return null
        val method = cls.methods.firstOrNull { m ->
            m.name == name && m.parameterCount == args.size
        } ?: return null
        return method.invoke(null, *args)
    }

    fun pingBinder(): Boolean = call("pingBinder") as? Boolean ?: false

    fun isPreV11(): Boolean = call("isPreV11") as? Boolean ?: true

    fun checkSelfPermission(): Int = call("checkSelfPermission") as? Int ?: -1

    fun requestPermission(code: Int) {
        shizukuClass?.methods
            ?.firstOrNull { it.name == "requestPermission" && it.parameterCount == 1 }
            ?.invoke(null, code)
    }

    fun getUid(): Int = call("getUid") as? Int ?: -1

    /**
     * 创建远程进程。方法名在 13.1.0 之前是 public，之后是 private，
     * 因此先按 public 找，再按 declared 找并 setAccessible。
     */
    fun newProcess(cmd: Array<String>, env: Array<String>?, dir: String?): Process? {
        val cls = shizukuClass ?: return null
        val types = arrayOf(Array<String>::class.java, Array<String>::class.java, String::class.java)
        val method = try {
            cls.getMethod("newProcess", *types)
        } catch (t: Throwable) {
            try {
                cls.getDeclaredMethod("newProcess", *types).also { it.isAccessible = true }
            } catch (t2: Throwable) {
                return null
            }
        }
        return method.invoke(null, cmd, env, dir) as? Process
    }
}

/**
 * 带超时地执行一段脚本。
 *
 * 必要性：某些设备的 `su` 会弹出授权对话框并**阻塞**，如果不设超时，
 * 「检测权限」会永远卡住。超时后强制关闭会话（close 会 destroy 进程，
 * 阻塞中的 readLine 随之返回 null）。
 */
internal fun execWithTimeout(session: ShellSession, script: String, timeoutMs: Long): String? {
    var result: String? = null
    val worker = Thread {
        result = session.exec(script)
    }.apply {
        isDaemon = true
        name = "dscope-probe"
        start()
    }
    worker.join(timeoutMs)
    if (worker.isAlive) {
        session.close()
        return null
    }
    // join 成功返回后，worker 的写入对当前线程可见
    return result
}

/**
 * Root 支持：直接 `su` 起一个 shell 会话。
 *
 * 先用文件系统快速判断是否存在 su（非 Root 设备上绝大多数情况直接返回，
 * 不必启动任何进程），再依次尝试常见调用方式。
 */
object RootSupport {

    /** 常见的 su 路径（Magisk / SuperSU / 老式 root 方案） */
    private val SU_PATHS = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/debug_ramdisk/su",
    )

    /** 快速预检：不启动进程，只判断 su 可执行文件是否存在 */
    fun hasSuBinary(): Boolean =
        SU_PATHS.any { path ->
            try {
                File(path).exists()
            } catch (t: Throwable) {
                false
            }
        } || pathHasSu()

    private fun pathHasSu(): Boolean = try {
        val path = System.getenv("PATH") ?: return false
        path.split(':').any { dir ->
            dir.isNotEmpty() && File(dir, "su").exists()
        }
    } catch (t: Throwable) {
        false
    }

    fun isAvailable(): Boolean = hasSuBinary()

    /** 尝试建立并验证 root shell，返回会话（失败返回 null） */
    fun newShellSession(): ShellSession? {
        // 没有 su 就不用白起进程
        if (!hasSuBinary()) return null

        val candidates = listOf(
            arrayOf("su", "-c", "sh"),
            arrayOf("su", "-mm", "-c", "sh"),
            arrayOf("su"),
            arrayOf("/system/xbin/su", "-c", "sh"),
            arrayOf("/system/bin/su", "-c", "sh"),
        )
        for (cmd in candidates) {
            val session = tryStart(cmd) ?: continue
            return session
        }
        return null
    }

    private fun tryStart(cmd: Array<String>): ShellSession? {
        var process: Process? = null
        return try {
            val started = ProcessBuilder(*cmd)
                .redirectErrorStream(false)
                .start()
            process = started
            val session = ShellSession(started, AccessLevel.ROOT, "uid=0(root)")
            val out = execWithTimeout(session, "id", ROOT_PROBE_TIMEOUT_MS)
            if (out != null && out.contains("uid=0")) {
                session
            } else {
                session.close()
                started.destroy()
                null
            }
        } catch (t: Throwable) {
            try {
                process?.destroy()
            } catch (_: Throwable) {
            }
            null
        }
    }

    /**
     * 探测超时。
     * 太短会让慢设备误判，太长会让「点了授权但没点」的用户卡在检测界面；
     * 8 秒是两者之间的折中。
     */
    private const val ROOT_PROBE_TIMEOUT_MS = 8_000L
}

/** 特权 shell 上的杂项探测：df、挂载表等 */
object ShellProbe {

    /** 返回 (总字节, 可用字节)，失败返回 null */
    suspend fun df(session: ShellSession, path: String): Pair<Long, Long>? =
        withContext(Dispatchers.IO) {
            val out = session.exec("df -k ${ShellSession.quote(path)} 2>/dev/null") ?: return@withContext null
            parseDf(out)
        }

    /** 解析 `df -k` 输出（末行）：Filesystem 1K-blocks Used Available ... */
    internal fun parseDf(output: String): Pair<Long, Long>? {
        val lines = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 2) return null
        val last = lines.last()
        val parts = last.split(Regex("\\s+"))
        if (parts.size < 4) return null
        val totalK = parts[1].toLongOrNull() ?: return null
        // 有的实现是 Used/Available，有的是 Used/Available%
        val availK = parts[3].toLongOrNull() ?: return null
        return (totalK * 1024) to (availK * 1024)
    }

    /** 读取真实块设备挂载点（过滤 proc/sysfs 等伪文件系统） */
    suspend fun realMounts(session: ShellSession): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val out = session.exec("cat /proc/mounts 2>/dev/null") ?: return@withContext emptyList()
            parseMounts(out)
        }

    internal fun parseMounts(output: String): List<Pair<String, String>> {
        val pseudoFs = setOf(
            "proc", "sysfs", "devtmpfs", "devpts", "tmpfs", "cgroup", "cgroup2",
            "selinuxfs", "debugfs", "tracefs", "bpf", "configfs", "functionfs",
            "pstore", "securityfs", "fusectl", "binder", "overlay", "none",
        )
        val result = LinkedHashMap<String, String>()
        for (line in output.lineSequence()) {
            val parts = line.split(Regex("\\s+"))
            if (parts.size < 3) continue
            val fsType = parts[2]
            if (fsType in pseudoFs) continue
            if (!parts[0].startsWith("/dev/")) continue
            result[parts[1]] = fsType
        }
        return result.map { it.key to it.value }
    }
}

/** 判断某个路径是否位于「伪文件系统」里（扫描根目录时必须剪枝，否则会陷入无限流） */
object ScanPrune {

    /** 扫描 `/` 时要跳过的目录（虚拟文件系统、无限流、无意义的大目录） */
    private val SKIP_ABSOLUTE = setOf(
        "/proc", "/sys", "/dev", "/acct", "/config", "/d", "/seccomp",
        "/sys/kernel/debug", "/sys/fs/selinux", "/proc/sys",
        "/data/vendor/ramdump", "/cache/lost+found",
    )

    fun shouldSkip(path: String): Boolean {
        if (path in SKIP_ABSOLUTE) return true
        // 目录名层面：lost+found 无意义且可能巨大
        val name = path.substringAfterLast('/')
        if (name == "lost+found") return true
        return false
    }

    /** 该路径是否是一个存在的目录（用于构建扫描根） */
    fun exists(path: String): Boolean = try {
        File(path).exists()
    } catch (t: Throwable) {
        false
    }
}

/** 扫描可访问性的统一入口：为某个访问级别创建合适的 Lister */
object AccessFactory {

    fun createLister(level: AccessLevel, context: Context?): Lister? = when (level) {
        AccessLevel.DIRECT -> DirectLister()
        AccessLevel.SHIZUKU -> ShizukuSupport.newShellSession()?.let { ShellLister(it) }
        AccessLevel.ROOT -> RootSupport.newShellSession()?.let { ShellLister(it) }
        AccessLevel.NONE -> null
    }
}
