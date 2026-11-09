package com.barohelp.app.dev

import com.barohelp.app.diagnostics.DiagnosticEvent
import com.barohelp.app.diagnostics.DiagnosticSink
import com.barohelp.app.diagnostics.SessionDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 구현 초깃값 제안이다. 승인된 보존 정책이 아니며 실측 후 이 설정에서만 조정한다. */
data class DiagnosticLogConfig(
    val maxFileBytes: Long = 1L shl 20,
    val maxTotalBytes: Long = 10L shl 20,
    val maxAgeMillis: Long = 7L * 24 * 60 * 60 * 1000,
    val queueCapacity: Int = 4_096,
    val retryAfterFailureMillis: Long = 30_000,
)

/**
 * debug 빌드의 지속 진단 로그. 앱 내부 `files/diagnostics/`에 JSONL로 남긴다.
 * 호출 스레드(Main)는 큐에 넣기만 하고 파일 입출력은 전용 스레드 하나가 순서대로 처리한다.
 * 배치를 쓸 때마다 flush하므로 강제 종료 시 유실은 아직 큐에서 꺼내지 않은 이벤트로 한정된다.
 * 같은 폴더의 모든 프로세스 파일을 합쳐 용량·기간 상한을 적용한다. 외부 저장소·네트워크로 보내지 않는다.
 */
class DiagnosticFileWriter(
    private val directory: File,
    private val config: DiagnosticLogConfig = DiagnosticLogConfig(),
    /** 프로세스별 파일을 분리하는 태그. 같은 파일에 여러 프로세스가 섞어 쓰지 않는다. */
    private val processTag: String = "main",
    private val wallMillis: () -> Long = System::currentTimeMillis,
    /** 원문 없는 고정 코드만 전달한다. 실패 상태로 바뀔 때 한 번만 호출한다. */
    private val onIoFailure: (String) -> Unit = {},
) : DiagnosticSink {
    private val queue = LinkedBlockingDeque<Any>(config.queueCapacity)
    private val dropped = AtomicLong()
    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    private val startedName = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(wallMillis()))
    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.ROOT)
    private val marker = File(directory, ACTIVE_MARKER)
    private var out: BufferedWriter? = null
    private var current: File? = null
    private var written = 0L
    private var fileIndex = 0
    private var retryAt = 0L
    private var failedStage: String? = null
    private var lastProcessRunId: String? = null
    private val thread = Thread(::run, "baro-diagnostics").apply { isDaemon = true; start() }

    override fun record(event: DiagnosticEvent) {
        if (queue.offerLast(event)) return
        // 큐가 가득 차도 세션 시작·종료는 가장 최근의 일반 이벤트 하나를 밀어내고 남긴다.
        if (critical(event)) {
            val victim = queue.lastOrNull { it is DiagnosticEvent && !critical(it) }
            if (victim != null && queue.removeLastOccurrence(victim)) {
                dropped.incrementAndGet()
                if (queue.offerLast(event)) return
            }
        }
        dropped.incrementAndGet()
    }

    private fun critical(event: DiagnosticEvent) = event.name.startsWith("session.") || event.name == "process.start"

    /** 지금까지 넣은 이벤트를 파일에 쓰고 flush할 때까지 기다린다. 테스트·종료 확인용. */
    fun flush(timeoutMillis: Long = 2_000): Boolean {
        val request = Flush()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        if (!queue.offerLast(request, timeoutMillis, TimeUnit.MILLISECONDS)) return false
        return request.done.await((deadline - System.nanoTime()).coerceAtLeast(0), TimeUnit.NANOSECONDS)
    }

    fun close(timeoutMillis: Long = 2_000) {
        flush(timeoutMillis)
        thread.interrupt()
        thread.join(timeoutMillis)
    }

    private fun run() {
        cleanup()
        val abandoned = runCatching { marker.takeIf(File::exists)?.readText()?.trim() }.getOrNull()
        if (abandoned != null) {
            writeLine(writerEvent("session.abandoned", "previousSessionId" to SessionDiagnostics.code(abandoned)))
            runCatching { marker.delete() }
        }
        val batch = ArrayList<Any>()
        while (true) {
            val first = try { queue.takeFirst() } catch (_: InterruptedException) { break }
            batch.clear()
            batch += first
            queue.drainTo(batch)
            val waiters = ArrayList<CountDownLatch>()
            for (item in batch) when (item) {
                is DiagnosticEvent -> write(item)
                is Flush -> waiters += item.done
            }
            flushFile()
            waiters.forEach(CountDownLatch::countDown)
        }
        runCatching { out?.close() }
    }

    private fun write(event: DiagnosticEvent) {
        lastProcessRunId = event.processRunId
        val lost = dropped.getAndSet(0)
        if (lost > 0) writeLine(writerEvent("diagnostic.drop_summary", "dropped" to lost))
        writeLine(json(event))
        when (event.name) {
            DiagnosticEvent.SESSION_START -> runCatching { marker.writeText(event.sessionId.orEmpty()) }
            DiagnosticEvent.SESSION_END -> runCatching { marker.delete() }
        }
    }

    private fun writeLine(line: String) {
        if (_failed.value && wallMillis() < retryAt) {
            dropped.incrementAndGet()
            return
        }
        try {
            val bytes = line.toByteArray(Charsets.UTF_8).size + 1L
            if (out == null || written + bytes > config.maxFileBytes) rotate()
            val writer = out ?: throw IOException("no file")
            writer.write(line)
            writer.write('\n'.code)
            written += bytes
            if (_failed.value) recover()
        } catch (_: IOException) {
            fail("WRITE")
        } catch (_: SecurityException) {
            fail("WRITE")
        }
    }

    private fun recover() {
        _failed.value = false
        val stage = failedStage ?: "UNKNOWN"
        failedStage = null
        writeLine(writerEvent("diagnostic.io_failure", "stage" to stage, "recovered" to true))
    }

    private fun flushFile() {
        try { out?.flush() } catch (_: IOException) { fail("FLUSH") }
    }

    private fun rotate() {
        runCatching { out?.close() }
        out = null
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("mkdirs")
        val file = File(directory, "diag-$startedName-$processTag-${++fileIndex}.jsonl")
        out = BufferedWriter(OutputStreamWriter(FileOutputStream(file, true), Charsets.UTF_8))
        current = file
        written = file.length()
        cleanup()
    }

    /** 기간이 지난 파일, 그다음 전체 상한을 넘는 가장 오래된 닫힌 파일부터 지운다. */
    private fun cleanup() {
        val files = directory.listFiles { file -> file.isFile && file.name.startsWith("diag-") && file.name.endsWith(".jsonl") }
            ?.sortedBy(File::lastModified) ?: return
        val now = wallMillis()
        val kept = files.filterNot { it != current && now - it.lastModified() > config.maxAgeMillis && it.delete() }.toMutableList()
        var total = kept.sumOf(File::length)
        for (file in kept) {
            if (total <= config.maxTotalBytes) break
            if (file == current) continue
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    private fun fail(stage: String) {
        runCatching { out?.close() }
        out = null
        retryAt = wallMillis() + config.retryAfterFailureMillis
        if (_failed.value) return
        failedStage = stage
        _failed.value = true
        onIoFailure("DIAG_IO_FAILURE_$stage")
    }

    private fun json(event: DiagnosticEvent): String = buildString {
        append('{')
        field("schemaVersion", SCHEMA_VERSION, first = true)
        field("ts", iso.format(Date(event.wallMillis)))
        field("elapsedMs", event.elapsedMillis)
        field("processRunId", event.processRunId)
        field("seq", event.seq)
        field("sessionId", event.sessionId)
        field("event", event.name)
        event.fields.forEach { (key, value) -> field(key, value) }
        append('}')
    }

    /** writer 자체 이벤트는 순서 번호 대신 파일 안의 줄 순서를 따른다. */
    private fun writerEvent(name: String, vararg fields: Pair<String, Any?>): String = buildString {
        append('{')
        field("schemaVersion", SCHEMA_VERSION, first = true)
        field("ts", iso.format(Date(wallMillis())))
        field("source", "writer")
        field("processRunId", lastProcessRunId)
        field("event", name)
        fields.forEach { (key, value) -> field(key, value) }
        append('}')
    }

    private fun StringBuilder.field(key: String, value: Any?, first: Boolean = false) {
        if (value == null) return
        if (!first) append(',')
        append('"').append(key).append("\":")
        when (value) {
            is Number, is Boolean -> append(value.toString())
            else -> {
                append('"')
                value.toString().forEach { char ->
                    when {
                        char == '"' -> append("\\\"")
                        char == '\\' -> append("\\\\")
                        char < ' ' -> append(String.format(Locale.ROOT, "\\u%04x", char.code))
                        else -> append(char)
                    }
                }
                append('"')
            }
        }
    }

    private class Flush { val done = CountDownLatch(1) }

    companion object {
        const val SCHEMA_VERSION = 1
        const val ACTIVE_MARKER = "active-session"
    }
}
