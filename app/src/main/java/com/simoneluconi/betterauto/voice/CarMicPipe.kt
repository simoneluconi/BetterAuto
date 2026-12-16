package com.simoneluconi.betterauto.voice

import android.content.Intent
import android.media.AudioFormat
import android.os.ParcelFileDescriptor
import android.speech.RecognizerIntent
import com.simoneluconi.betterauto.audio.CarMicrophone
import java.io.FileOutputStream
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * The car's microphone as a speech recognizer's audio source: its sound through a pipe, in its own format. Shared by
 * the voice commands and the dictated replies. [close] stops the microphone and the pipe.
 */
internal class CarMicPipe private constructor(private val queue: LinkedBlockingQueue<ByteArray>) {
    fun close() {
        CarMicrophone.stop()
        queue.offer(ByteArray(0))
    }

    companion object {
        /** Puts the car's microphone on [intent]; null if the car has none. */
        fun attach(intent: Intent): CarMicPipe? {
            val format = CarMicrophone.format.value ?: return null
            val (read, write) = ParcelFileDescriptor.createPipe()
            val queue = LinkedBlockingQueue<ByteArray>()
            if (!CarMicrophone.start { pcm -> queue.offer(pcm) }) {
                read.close()
                write.close()
                return null
            }
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, format.channels)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, format.sampleRate)
            // The connection's thread must never wait on the recognizer: a queue and a writer of our own
            thread(name = "VoiceFeed") {
                runCatching {
                    FileOutputStream(write.fileDescriptor).use { out ->
                        while (true) {
                            val chunk = queue.take()
                            if (chunk.isEmpty()) break
                            out.write(chunk)
                        }
                    }
                }
                runCatching { write.close() }
                runCatching { read.close() }
            }
            return CarMicPipe(queue)
        }
    }
}
