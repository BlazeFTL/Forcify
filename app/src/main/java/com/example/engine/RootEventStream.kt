package com.example.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader

/** One "am_proc_start" record of the Android event log: something started a process. */
data class ProcStartEvent(
    val epochMs: Long,
    val pid: Int,
    val uid: Int,
    val processName: String,
    /** "service", "broadcast", "content provider", "activity", "top-activity", "added application"... */
    val hostingType: String,
    /** Component that caused the start. For providers this is only the class name. */
    val component: String
) {
    /** Starts caused by the user opening the app. These are never wake-ups. */
    val isUserVisible: Boolean
        get() = hostingType.contains("activity", ignoreCase = true) ||
            hostingType.equals("added application", ignoreCase = true)
}

/**
 * Streams the Android event log through root, with no polling.
 * ActivityManager writes a record every time it starts a process and says why
 * (service, broadcast, content provider...). That is what lets ForCify name the exact
 * component that woke an app.
 */
object RootEventStream {

    private val _events = MutableSharedFlow<ProcStartEvent>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<ProcStartEvent> = _events.asSharedFlow()

    @Volatile var isRunning: Boolean = false
        private set

    @Volatile private var process: Process? = null
    private var job: Job? = null

    private val LINE = Regex("""^\s*(\d+)\.(\d+)\s+.*?am_proc_start:\s*\[(.*)]\s*$""")

    @Synchronized
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            var failures = 0
            while (isActive) {
                val startedAt = System.currentTimeMillis()
                try {
                    runOnce()
                } catch (e: Exception) {
                    // su denied, logcat missing or stream closed
                }
                isRunning = false
                val ranFor = System.currentTimeMillis() - startedAt
                failures = if (ranFor > 60_000L) 0 else (failures + 1).coerceAtMost(6)
                delay(5_000L * failures.coerceAtLeast(1))
            }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        killProcess()
        isRunning = false
    }

    private fun killProcess() {
        try { process?.destroy() } catch (e: Exception) { }
        process = null
    }

    private fun runOnce() {
        val proc = Runtime.getRuntime().exec("su")
        process = proc
        val startMs = System.currentTimeMillis()
        try {
            val os = DataOutputStream(proc.outputStream)
            // -T 1 prints the newest record and keeps streaming. Older lines are ignored below.
            os.writeBytes("exec logcat -b events -v epoch -T 1 am_proc_start:I '*:S'\n")
            os.flush()
            isRunning = true
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            while (true) {
                val line = reader.readLine() ?: break
                val event = parse(line) ?: continue
                if (event.epochMs < startMs - 1_000L) continue
                _events.tryEmit(event)
            }
        } finally {
            try { proc.destroy() } catch (e: Exception) { }
            if (process === proc) process = null
        }
    }

    internal fun parse(line: String): ProcStartEvent? {
        val m = LINE.find(line) ?: return null
        val seconds = m.groupValues[1].toLongOrNull() ?: return null
        val millis = m.groupValues[2].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        val fields = m.groupValues[3].split(",", limit = 6).map { it.trim() }
        if (fields.size < 5) return null
        val pid = fields[1].toIntOrNull() ?: return null
        val uid = fields[2].toIntOrNull() ?: return null
        val component = fields.getOrNull(5).orEmpty().trim('{', '}', ' ')
        return ProcStartEvent(
            epochMs = seconds * 1000L + millis,
            pid = pid,
            uid = uid,
            processName = fields[3],
            hostingType = fields[4].trim('{', '}'),
            component = component
        )
    }

    /**
     * One-shot read of the event log buffer, newest first. Used when monitoring is switched on,
     * to show what already woke the app before.
     */
    suspend fun readRecent(maxLines: Int = 800): List<ProcStartEvent> {
        val cmd = "logcat -b events -d -v epoch -t $maxLines am_proc_start:I '*:S' 2>/dev/null"
        val out = RootExecutor.executeCommand(cmd).getOrNull().orEmpty()
        return out.lineSequence().mapNotNull { parse(it) }.toList().asReversed()
    }
}
