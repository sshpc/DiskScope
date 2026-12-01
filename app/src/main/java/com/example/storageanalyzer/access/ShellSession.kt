package com.example.storageanalyzer.access

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/**
 * 一条持久化的特权 shell（root 或 Shizuku-shell）。
 *
 * 协议：写入一段脚本，随后写入 `echo <MAGIC><seq>`；读取 stdout 直到看到该标记行。
 *
 * 为什么不会死锁：
 * - 脚本本身很短（受 [ShellLister] 的字符上限约束），远小于管道缓冲（64KB），写完不会被阻塞；
 * - 标记行前的空 `echo` 保证标记独占一行（即使上一条命令输出没有换行符）；
 * - stderr 由独立线程持续抽干，避免子进程因 stderr 写满而卡死。
 */
class ShellSession(
    private val process: Process,
    val level: AccessLevel,
    /** 例如 "uid=0(root)" 或 "uid=2000(shell)" */
    val identity: String,
) : Closeable {

    private val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
    private val reader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8))

    private var seq = 0L
    private val magic = "__DSCOPE_${System.nanoTime().toString(16)}_"

    /** 抽干 stderr 的守护线程：内容丢弃，只为防止子进程阻塞 */
    private val drainThread = Thread {
        try {
            val err = BufferedReader(InputStreamReader(process.errorStream, Charsets.UTF_8))
            while (true) {
                if (err.readLine() == null) break
            }
        } catch (_: Throwable) {
            // 进程结束或管道关闭，正常退出
        }
    }.apply {
        isDaemon = true
        name = "dscope-stderr"
        start()
    }

    @Volatile
    var dead: Boolean = false
        private set

    val isAlive: Boolean get() = !dead && process.isAlive

    /**
     * 执行脚本并返回 stdout。
     * 失败（会话已死、IO 异常）返回 null。
     */
    @Synchronized
    fun exec(script: String): String? {
        if (!isAlive) {
            dead = true
            return null
        }
        return try {
            seq += 1
            val marker = magic + seq
            writer.write(script)
            if (!script.endsWith("\n")) writer.write("\n")
            // 先补一个空行，保证标记独占一行
            writer.write("echo\n")
            writer.write("echo $marker\n")
            writer.flush()

            val sb = StringBuilder(4096)
            while (true) {
                val line = reader.readLine() ?: run {
                    dead = true
                    return null
                }
                if (line == marker) break
                sb.append(line).append('\n')
            }
            sb.toString()
        } catch (e: Exception) {
            dead = true
            null
        }
    }

    override fun close() {
        dead = true
        try {
            writer.write("exit\n")
            writer.flush()
        } catch (_: Exception) {
        }
        try {
            writer.close()
        } catch (_: Exception) {
        }
        try {
            if (process.isAlive) process.destroy()
        } catch (_: Exception) {
        }
        try {
            reader.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        /** 单引号包裹路径，供 shell 安全使用（含单引号的路径用 '\'' 转义） */
        fun quote(path: String): String = "'" + path.replace("'", "'\\''") + "'"
    }
}
