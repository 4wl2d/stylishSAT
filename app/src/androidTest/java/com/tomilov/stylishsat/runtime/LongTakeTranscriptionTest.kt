package com.tomilov.stylishsat.runtime

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tomilov.stylishsat.ai.ModelCatalog
import com.tomilov.stylishsat.ai.RuntimeServices
import com.tomilov.stylishsat.domain.ContentPackCodec
import com.tomilov.stylishsat.speech.WaveAudio
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Opt-in, with the pinned Whisper model installed: a take longer than one 30-second window must come back whole. */
@RunWith(AndroidJUnit4::class)
class LongTakeTranscriptionTest {
    @Test fun aLongRecordingLosesNoSentences(): Unit = runBlocking {
        assumeTrue("Pass -e runtimeValidation true after provisioning pinned models", InstrumentationRegistry.getArguments().getString("runtimeValidation") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = RuntimeServices.get(context)
        assumeTrue(runtime.downloads.isInstalled(ModelCatalog.whisper))
        val bank = ContentPackCodec.decode(context.assets.open("content/seed-v1.json").bufferedReader().readText())
        val exercise = bank.exercises.first { it.id == "listening-v3-recycling-induction-q01" }
        val take = File.createTempFile("long-take-", ".wav", context.cacheDir)
        try {
            take.writeBytes(decode(context, exercise.audioAssetPath!!).let { WaveAudio.header(it.size) + it })
            assertTrue("The bundled clip lasts over two minutes", WaveAudio.durationMillis(take.length()) > 120_000)
            val text = runtime.speechTranscriber.transcribe(take).text
            fun words(value: String) = value.split(Regex("\\s+")).count { it.isNotBlank() }
            val expected = words(exercise.transcript!!)
            assertTrue("Recognised ${words(text)} of $expected words", words(text) >= expected * 0.9)
        } finally { take.delete() }
    }

    /** The bundled mono 48 kHz clip as the recorder's 16 kHz samples. */
    private fun decode(context: Context, asset: String): ByteArray {
        val extractor = MediaExtractor()
        val pcm = ByteArrayOutputStream()
        try {
            context.assets.openFd(asset).use { extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            val format = extractor.getTrackFormat(0)
            assertEquals(48_000, format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
            assertEquals(1, format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            extractor.selectTrack(0)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var sent = false
                while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
                    if (!sent) codec.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { index ->
                        val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                        sent = size < 0
                        codec.queueInputBuffer(index, 0, size.coerceAtLeast(0), extractor.sampleTime.coerceAtLeast(0), if (sent) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        extractor.advance()
                    }
                    val index = codec.dequeueOutputBuffer(info, 10_000)
                    if (index >= 0) {
                        pcm.write(ByteArray(info.size).also { codec.getOutputBuffer(index)!!.position(info.offset).let { output -> (output as ByteBuffer).get(it) } })
                        codec.releaseOutputBuffer(index, false)
                    }
                }
            } finally { codec.release() }
        } finally { extractor.release() }
        val source = ByteBuffer.wrap(pcm.toByteArray()).order(ByteOrder.nativeOrder()).asShortBuffer()
        val result = ByteBuffer.allocate(source.remaining() / 3 * 2).order(ByteOrder.LITTLE_ENDIAN)
        while (source.remaining() >= 3) result.putShort(((source.get() + source.get() + source.get()) / 3).toShort())
        return result.array()
    }
}
