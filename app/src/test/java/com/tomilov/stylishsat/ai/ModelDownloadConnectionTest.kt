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
}
