package com.barohelp.app.dev

import com.barohelp.app.diagnostics.SessionDiagnostics
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch

class DiagnosticFileWriterTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `세션 이벤트를 순서 번호가 있는 JSONL로 남기고 종료하면 진행 표식을 지운다`() {
        val dir = temp.newFolder("diagnostics")
        val writer = DiagnosticFileWriter(dir)
        val hub = SessionDiagnostics(writer)
        hub.startSession()
        hub.event("rule.evaluated", "reasonCode" to "OCR_EMPTY")
        hub.end("FAILED", "OCR_EMPTY")
        assertTrue(writer.flush())
        val lines = lines(dir)
        assertTrue(lines.all { it.startsWith("{\"schemaVersion\":1,") && it.endsWith("}") })
        assertEquals(listOf("session.start", "rule.evaluated", "session.end"), lines.map { field(it, "event") })
        assertEquals(listOf("1", "2", "3"), lines.map { field(it, "seq") })
        assertEquals("OCR_EMPTY", field(lines.last(), "reasonCode"))
        assertFalse(File(dir, DiagnosticFileWriter.ACTIVE_MARKER).exists())
        writer.close()
    }

    @Test fun `화면 글자와 요청 원문은 기록하지 않고 고정 코드만 남긴다`() {
        val dir = temp.newFolder("diagnostics")
        val writer = DiagnosticFileWriter(dir)
        val hub = SessionDiagnostics(writer)
        hub.startSession()
        hub.event("rule.evaluated", "reasonCode" to "서울역 센티널", "screenKind" to "results", "detail" to listOf("센티널"))
        hub.end("FAILED", "부산 센티널")
        writer.flush()
        val text = lines(dir).joinToString("\n")
        assertFalse(text.contains("센티널"))
        assertFalse(text.contains("서울"))
        assertTrue(text.contains("\"screenKind\":\"results\""))
        assertTrue(text.contains("REDACTED"))
        writer.close()
    }

    @Test fun `원문 기록은 스위치를 켠 동안만 raw 이벤트로 남고 일반 이벤트의 원문 차단은 유지된다`() {
        val dir = temp.newFolder("diagnostics")
        val writer = DiagnosticFileWriter(dir)
        var enabled = false
        val hub = SessionDiagnostics(writer, rawTextEnabled = { enabled })
        hub.startSession()
        hub.rawText("interpret.input", "text" to "꺼짐 센티널")
        enabled = true
        hub.rawText("interpret.input", "text" to "서울에서 \"부산\"\n12시", "unresolved" to listOf("두 명", "오후쯤"))
        hub.event("rule.evaluated", "reasonCode" to "일반 센티널")
        writer.flush()
        val lines = lines(dir)
        val text = lines.joinToString("\n")
        assertFalse(text.contains("꺼짐 센티널"))
        assertFalse(text.contains("일반 센티널"))
        val raw = lines.single { field(it, "event") == "raw.interpret.input" }
        assertTrue(raw.contains("\"text\":\"서울에서 \\\"부산\\\"\\u000a12시\""))
        assertTrue(raw.contains("\"unresolved\":\"두 명 | 오후쯤\""))
        assertTrue(lines.all { it.startsWith("{") && it.endsWith("}") })
        writer.close()
    }

    @Test fun `sink가 없으면 스위치를 켜도 원문을 만들지 않는다`() {
        val events = mutableListOf<com.barohelp.app.diagnostics.DiagnosticEvent>()
        SessionDiagnostics(null, rawTextEnabled = { true }).rawText("interpret.input", "text" to "센티널")
        SessionDiagnostics({ events += it }, rawTextEnabled = { false }).rawText("interpret.input", "text" to "센티널")
        assertTrue(events.isEmpty())
    }

    @Test fun `파일 크기 상한마다 나누고 전체 용량과 보존 기간을 지킨다`() {
        val dir = temp.newFolder("diagnostics")
        val old = File(dir, "diag-old-main-1.jsonl").apply { writeText("{}\n"); setLastModified(System.currentTimeMillis() - 8L * 24 * 3_600_000) }
        val recent = File(dir, "diag-recent-main-1.jsonl").apply { writeText("{}\n"); setLastModified(System.currentTimeMillis() - 24L * 3_600_000) }
        val config = DiagnosticLogConfig(maxFileBytes = 600, maxTotalBytes = 2_000)
        val writer = DiagnosticFileWriter(dir, config)
        val hub = SessionDiagnostics(writer)
        repeat(60) { hub.event("observation.changed", "observationVersion" to it.toLong(), "nodeCount" to 120) }
        writer.flush()
        val files = dir.listFiles { f -> f.name.endsWith(".jsonl") }!!.toList()
        assertFalse(old.exists())
        assertTrue(files.size >= 2)
        assertTrue(files.all { it.length() <= config.maxFileBytes })
        assertTrue(files.sumOf(File::length) <= config.maxTotalBytes + config.maxFileBytes)
        assertFalse("가장 오래된 닫힌 파일부터 지운다", recent.exists())
        writer.close()
    }

    @Test fun `저장 실패는 한 번만 알리고 호출자를 막거나 예외를 던지지 않는다`() {
        val blocker = temp.newFile("not-a-directory")
        val failures = mutableListOf<String>()
        val writer = DiagnosticFileWriter(File(blocker, "diagnostics"), onIoFailure = { failures += it })
        val hub = SessionDiagnostics(writer)
        repeat(20) { hub.event("observation.changed", "observationVersion" to it.toLong()) }
        hub.startSession()
        hub.end("FAILED", "OCR_EMPTY")
        assertTrue(writer.flush())
        assertTrue(writer.failed.value)
        assertEquals(listOf("DIAG_IO_FAILURE_WRITE"), failures)
        writer.close()
    }

    @Test fun `큐가 가득 차면 유실 수를 남기고 세션 시작과 종료는 보존한다`() {
        val dir = temp.newFolder("diagnostics")
        val gate = CountDownLatch(1)
        val writer = DiagnosticFileWriter(dir, DiagnosticLogConfig(queueCapacity = 4), wallMillis = {
            if (Thread.currentThread().name == "baro-diagnostics") gate.await()
            System.currentTimeMillis()
        })
        val hub = SessionDiagnostics(writer)
        hub.startSession()
        repeat(10) { hub.event("observation.changed", "observationVersion" to it.toLong()) }
        hub.end("STOPPED", "USER_STOP")
        gate.countDown()
        assertTrue(writer.flush())
        val lines = lines(dir)
        val events = lines.map { field(it, "event") }
        assertTrue(events.contains("session.start"))
        assertTrue(events.contains("session.end"))
        assertEquals("8", field(lines.single { field(it, "event") == "diagnostic.drop_summary" }, "dropped"))
        writer.close()
    }

    @Test fun `종료 기록 없이 끝난 이전 프로세스의 세션을 중단된 세션으로 남긴다`() {
        val dir = temp.newFolder("diagnostics")
        val first = DiagnosticFileWriter(dir)
        val id = SessionDiagnostics(first).startSession()
        first.close()
        assertTrue(File(dir, DiagnosticFileWriter.ACTIVE_MARKER).exists())
        val second = DiagnosticFileWriter(dir)
        SessionDiagnostics(second).event("process.start")
        second.flush()
        val abandoned = lines(dir).single { field(it, "event") == "session.abandoned" }
        assertEquals(id, field(abandoned, "previousSessionId"))
        assertFalse(File(dir, DiagnosticFileWriter.ACTIVE_MARKER).exists())
        second.close()
    }

    private fun lines(dir: File) = dir.listFiles { f -> f.name.endsWith(".jsonl") }!!.sortedBy { it.name }
        .flatMap { it.readLines() }.filter { it.isNotBlank() }

    private fun field(line: String, key: String): String? =
        Regex("\"$key\":(\"([^\"]*)\"|[^,}]+)").find(line)?.let { it.groupValues[2].ifEmpty { it.groupValues[1] } }
}
