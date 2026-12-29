package com.tomilov.stylishsat.ai

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ModelDownloadConnectionTest {
    @get:Rule val temp = TemporaryFolder()
    private val bytes = "verified model fixture".toByteArray()
    private val spec = ModelSpec("test", "Test", "test.bin", "https://fixture.invalid/model", bytes.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })

    private open class Connection(
        url: URL, val code: Int = 200, val body: ByteArray = byteArrayOf(),
        val headers: Map<String, String> = emptyMap(), val failure: IOException? = null,
    ) : HttpURLConnection(url) {
        var disconnects = 0
        var bodyClosed = false
        override fun connect() = Unit
        override fun usingProxy() = false
        override fun disconnect() { disconnects++ }
        override fun getResponseCode(): Int { failure?.let { throw it }; return code }
        override fun getHeaderField(name: String): String? = headers[name]
        override fun getContentLengthLong() = body.size.toLong()
        override fun getInputStream(): InputStream = object : ByteArrayInputStream(body) {
            override fun close() { bodyClosed = true; super.close() }
        }
    }

    private suspend fun terminal(manager: ModelDownloadManager): DownloadState = withTimeout(5_000) {
        manager.state.first { it is DownloadState.Failed || it is DownloadState.Installed || it is DownloadState.Paused }
    }

    private fun runDownload(block: suspend (File, CoroutineScope) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try { block(temp.newFolder(), scope) }
        finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    private fun seedUnpublishedAndInstalledFiles(dir: File) {
        File(dir, "${spec.fileName}.part").writeBytes(bytes.take(4).toByteArray())
        File(dir, spec.fileName).writeText("previous installed model")
        File(dir, "${spec.fileName}.sha256").writeText("previous receipt")
    }

    private fun assertFailurePreservesFiles(dir: File) {
        assertArrayEquals(bytes.take(4).toByteArray(), File(dir, "${spec.fileName}.part").readBytes())
        assertEquals("previous installed model", File(dir, spec.fileName).readText())
        assertEquals("previous receipt", File(dir, "${spec.fileName}.sha256").readText())
    }

    @Test fun lowStorageStopsBeforeOpeningAnyConnectionAndPreservesThePartialDownload() = runDownload { dir, scope ->
        seedUnpublishedAndInstalledFiles(dir)
        var opened = false
        val manager = ModelDownloadManager(dir, scope, available = { 0L }) {
            opened = true
            error("No network expected")
        }
        manager.start(spec)
        assertTrue(terminal(manager) is DownloadState.Failed)
        assertFalse(opened)
        assertFailurePreservesFiles(dir)
    }

    @Test fun responseTimeoutAndIoFailureCloseTheUnpublishedHop() = runDownload { root, scope ->
        listOf(SocketTimeoutException("timeout"), IOException("opening failed")).forEachIndexed { index, failure ->
            val dir = File(root, "$index").apply { mkdirs() }
            seedUnpublishedAndInstalledFiles(dir)
            val connection = Connection(URL(spec.url), failure = failure)
            val manager = ModelDownloadManager(dir, scope, File::getUsableSpace) { connection }
            manager.start(spec)
            assertTrue(terminal(manager) is DownloadState.Failed)
            assertEquals(1, connection.disconnects)
            manager.cancel() // A failed hop must no longer be retained as active.
            assertEquals(1, connection.disconnects)
            assertFailurePreservesFiles(dir)
        }
    }

    @Test fun configurationFailureAlsoClosesTheCreatedHop() = runDownload { dir, scope ->
        seedUnpublishedAndInstalledFiles(dir)
        val connection = object : Connection(URL(spec.url)) {
            override fun setRequestProperty(key: String, value: String) { throw IllegalStateException("configuration failed") }
        }
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace) { connection }
        manager.start(spec)
        assertTrue(terminal(manager) is DownloadState.Failed)
        assertEquals(1, connection.disconnects)
        assertFailurePreservesFiles(dir)
    }

    @Test fun missingMalformedAndInsecureRedirectsCloseEveryHop() = runDownload { root, scope ->
        listOf(null, "https://[invalid", "http://fixture.invalid/insecure").forEachIndexed { index, location ->
            val dir = File(root, "$index").apply { mkdirs() }
            seedUnpublishedAndInstalledFiles(dir)
            val connection = Connection(URL(spec.url), code = 302, headers = location?.let { mapOf("Location" to it) }.orEmpty())
            var calls = 0
            val manager = ModelDownloadManager(dir, scope, File::getUsableSpace) { calls++; connection }
            manager.start(spec)
            assertTrue(terminal(manager) is DownloadState.Failed)
            assertEquals(1, calls)
            assertEquals(1, connection.disconnects)
            assertFailurePreservesFiles(dir)
        }
    }

    @Test fun redirectLimitClosesAllSixHopsAndPreservesStaging() = runDownload { dir, scope ->
        seedUnpublishedAndInstalledFiles(dir)
        val hops = mutableListOf<Connection>()
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace) { url ->
            Connection(url, code = 307, headers = mapOf("Location" to "/next")).also(hops::add)
        }
        manager.start(spec)
        assertTrue(terminal(manager) is DownloadState.Failed)
        assertEquals(6, hops.size)
        assertTrue(hops.all { it.disconnects == 1 })
        assertFailurePreservesFiles(dir)
    }

    @Test fun redirectChainTransfersOnlyTheFinalHopAndResumesExactBytes() = runDownload { dir, scope ->
        File(dir, "${spec.fileName}.part").writeBytes(bytes.take(4).toByteArray())
        val hops = mutableListOf<Connection>()
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace) { url ->
            val hop = if (hops.size < 2) Connection(url, code = 308, headers = mapOf("Location" to "/hop-${hops.size + 1}"))
                else Connection(url, code = 206, body = bytes.drop(4).toByteArray(),
                    headers = mapOf("Content-Range" to "bytes 4-${bytes.lastIndex}/${bytes.size}"))
            hop.also(hops::add)
        }
        manager.start(spec)
        assertTrue(terminal(manager) is DownloadState.Installed)
        assertEquals(listOf("/model", "/hop-1", "/hop-2"), hops.map { it.url.path })
        assertTrue(hops.all { it.disconnects == 1 && it.getRequestProperty("Range") == "bytes=4-" &&
            it.getRequestProperty("Accept-Encoding") == "identity" && !it.instanceFollowRedirects })
        assertTrue(hops.last().bodyClosed)
        assertArrayEquals(bytes, manager.modelFile(spec)!!.readBytes())
        assertEquals(spec.sha256, File(dir, "${spec.fileName}.sha256").readText())
    }

    @Test fun fullResponseResetsPartialBytesInsteadOfAppending() = runDownload { dir, scope ->
        File(dir, "${spec.fileName}.part").writeText("bad prefix")
        val connection = Connection(URL(spec.url), body = bytes)
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace) { connection }
        manager.start(spec)
        assertTrue(terminal(manager) is DownloadState.Installed)
        assertArrayEquals(bytes, manager.modelFile(spec)!!.readBytes())
        assertEquals(1, connection.disconnects)
        assertTrue(connection.bodyClosed)
    }

    @Test fun mismatchedRangeNeverTouchesPartialInstalledOrReceiptBytes() = runDownload { dir, scope ->
        seedUnpublishedAndInstalledFiles(dir)
        val connection = Connection(URL(spec.url), code = 206, body = bytes,
            headers = mapOf("Content-Range" to "bytes 0-${bytes.lastIndex}/${bytes.size}"))
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace) { connection }
        manager.start(spec)
        assertTrue(terminal(manager) is DownloadState.Failed)
        assertEquals(1, connection.disconnects)
        assertFailurePreservesFiles(dir)
    }

    @Test fun cancellationWhileOpeningClosesTheHopAndCanResume() = runDownload { dir, scope ->
        seedUnpublishedAndInstalledFiles(dir)
        val opening = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val connection = object : Connection(URL(spec.url)) {
            override fun getResponseCode(): Int {
                opening.countDown()
                check(disconnected.await(5, TimeUnit.SECONDS))
                throw IOException("disconnected during response")
            }
            override fun disconnect() { super.disconnect(); disconnected.countDown() }
        }
        val resumed = Connection(URL(spec.url), code = 206, body = bytes.drop(4).toByteArray(),
            headers = mapOf("Content-Range" to "bytes 4-${bytes.lastIndex}/${bytes.size}"))
        var calls = 0
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace) { if (calls++ == 0) connection else resumed }
        manager.start(spec)
        assertTrue(opening.await(5, TimeUnit.SECONDS))
        manager.cancel()
        assertTrue(terminal(manager) is DownloadState.Paused)
        assertTrue(connection.disconnects >= 1)
        assertFailurePreservesFiles(dir)
        manager.start(spec)
        withTimeout(5_000) { manager.state.first { it is DownloadState.Installed || it is DownloadState.Failed } }
        assertTrue(manager.state.value is DownloadState.Installed)
        assertEquals(1, resumed.disconnects)
        assertArrayEquals(bytes, manager.modelFile(spec)!!.readBytes())
    }

    /** Answers a Range request with the rest of the file and drops the line after [sent] bytes. */
    private fun serve(url: URL, from: Int, sent: Int) = object : Connection(url, code = if (from == 0) 200 else 206, body = bytes.copyOfRange(from, bytes.size),
        headers = if (from == 0) emptyMap() else mapOf("Content-Range" to "bytes $from-${bytes.lastIndex}/${bytes.size}")) {
        override fun getInputStream(): InputStream = ByteArrayInputStream(body, 0, sent)
    }

    @Test fun aDroppedConnectionContinuesByItselfFromTheSavedPart() = runDownload { dir, scope ->
        var at = 0
        val connections = mutableListOf<Connection>()
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace, retryDelayMillis = 1) { url ->
            val sent = if (connections.size < 2) 5 else bytes.size - at
            serve(url, at, sent).also { connections += it; at += sent }
        }
        manager.start(spec)
        assertTrue(terminal(manager) is DownloadState.Installed)
        assertEquals(listOf(null, "bytes=5-", "bytes=10-"), connections.map { it.getRequestProperty("Range") })
        assertTrue(connections.all { it.disconnects == 1 })
        assertArrayEquals(bytes, manager.modelFile(spec)!!.readBytes())
    }

    @Test fun aConnectionThatKeepsDroppingStopsAfterThreeRetriesAndKeepsThePart() = runDownload { dir, scope ->
        var calls = 0
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace, retryDelayMillis = 1) { url -> serve(url, calls++, 1) }
        manager.start(spec)
        assertEquals(DownloadProblem.NO_CONNECTION, (terminal(manager) as DownloadState.Failed).problem)
        assertEquals(4, calls)
        assertEquals(4L, manager.partialBytes(spec))
    }

    @Test fun pausingBetweenRetriesStaysPaused() = runDownload { dir, scope ->
        var calls = 0
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace, retryDelayMillis = 60_000) { url -> calls++; serve(url, 0, 5) }
        manager.start(spec)
        withTimeout(5_000) { while (manager.partialBytes(spec) < 5) delay(5) }
        manager.cancel()
        assertTrue(terminal(manager) is DownloadState.Paused)
        assertEquals(1, calls)
        assertEquals(5L, manager.partialBytes(spec))
    }

    @Test fun aRetryNeverMovesFromWifiToMobileDataWithoutAsking() = runDownload { dir, scope ->
        var metered = false
        var calls = 0
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace, metered = { metered }, retryDelayMillis = 1) { url ->
            calls++; metered = true; serve(url, 0, 5)
        }
        manager.start(spec)
        assertEquals(DownloadProblem.NO_CONNECTION, (terminal(manager) as DownloadState.Failed).problem)
        assertEquals(1, calls)
    }

    @Test fun eachFailureHasItsOwnReason() = runDownload { root, scope ->
        fun failure(name: String, available: Long = Long.MAX_VALUE, connection: (URL) -> HttpURLConnection) = runBlocking {
            val manager = ModelDownloadManager(File(root, name), scope, { available }, retryDelayMillis = 1, connectionFactory = connection)
            manager.start(spec)
            terminal(manager) as DownloadState.Failed
        }
        assertEquals(DownloadProblem.NO_CONNECTION, failure("offline") { Connection(it, failure = java.net.UnknownHostException("host")) }.problem)
        assertEquals(DownloadProblem.SERVER, failure("server") { Connection(it, code = 503) }.problem)
        assertEquals(DownloadProblem.DAMAGED, failure("damaged") { Connection(it, body = ByteArray(bytes.size)) }.problem)
        val full = failure("full", available = 1_000) { error("No network expected") }
        assertEquals(DownloadProblem.STORAGE, full.problem)
        assertEquals(1_000L, full.freeBytes)
        assertTrue(full.neededBytes > bytes.size)
    }

    @Test fun anUpdateLeavesRoomForAndroidsOwnCopy() = runDownload { root, scope ->
        // Enough for the file, not for the file and what has to stay free.
        val tight = ModelDownloadManager(root, scope, { 300_000_000 }, reserve = { it.sizeBytes + 512_000_000 }) { error("No network expected") }
        tight.start(spec)
        val failed = terminal(tight) as DownloadState.Failed
        assertEquals(DownloadProblem.STORAGE, failed.problem)
        assertEquals(512_000_000L + 2 * bytes.size, failed.neededBytes)
    }

    @Test fun removingAModelDeletesOnlyItsFilesAndTheNextDownloadStartsOver() = runDownload { dir, scope ->
        val names = listOf("", ".part", ".sha256", ".sha256.part").map { spec.fileName + it }
        names.forEach { File(dir, it).writeText("old") }
        val other = File(dir, "other.bin").apply { writeText("another model") }
        val connections = mutableListOf<Connection>()
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace) { url -> Connection(url, body = bytes).also(connections::add) }
        assertTrue(manager.remove(spec))
        assertEquals(listOf(other), dir.listFiles()!!.toList())
        assertEquals(DownloadState.Idle, manager.state.value)
        manager.start(spec)
        assertTrue(terminal(manager) is DownloadState.Installed)
        assertNull(connections.single().getRequestProperty("Range"))
    }

    @Test fun aModelBeingDownloadedIsNotRemoved() = runDownload { dir, scope ->
        val opening = CountDownLatch(1)
        val release = CountDownLatch(1)
        val manager = ModelDownloadManager(dir, scope, File::getUsableSpace) { url ->
            opening.countDown(); check(release.await(5, TimeUnit.SECONDS)); Connection(url, body = bytes)
        }
        manager.start(spec)
        assertTrue(opening.await(5, TimeUnit.SECONDS))
        assertFalse(manager.remove(spec))
        release.countDown()
        assertTrue(terminal(manager) is DownloadState.Installed)
    }
}
