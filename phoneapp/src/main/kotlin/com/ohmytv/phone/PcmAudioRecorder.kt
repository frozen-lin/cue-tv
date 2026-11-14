package com.ohmytv.phone

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * 原生 PCM 录音采集。
 *
 * 固定 16kHz、16bit、单声道，与 TV 端 ASR 音频约定一致。
 * 采集在后台线程进行，[stop] 返回已采集的 PCM 字节。
 */
class PcmAudioRecorder {

    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private var recording = false
    private val chunks = ByteArrayOutputStream()

    /** 开始采集；若上一次未停止会先收尾。 */
    fun start() {
        stop()

        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        if (minBuffer <= 0) {
            throw IOException("录音缓冲区不可用")
        }
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            CHANNEL,
            ENCODING,
            maxOf(minBuffer, MIN_BUFFER_BYTES),
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IOException("录音初始化失败")
        }

        chunks.reset()
        audioRecord = record
        record.startRecording()
        recording = true
        recordThread = Thread {
            val buffer = ByteArray(READ_BUFFER_BYTES)
            while (recording) {
                val read = record.read(buffer, 0, buffer.size)
                if (read > 0) {
                    chunks.write(buffer, 0, read)
                }
            }
        }.apply { start() }
    }

    /** 停止采集并返回 PCM 字节；未在录音时返回空数组。 */
    fun stop(): ByteArray {
        recording = false
        val record = audioRecord ?: return ByteArray(0)
        audioRecord = null
        try {
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                record.stop()
            }
        } catch (_: IllegalStateException) {
            // 未真正开始采集时 stop 会抛错，忽略。
        }
        recordThread?.join()
        recordThread = null
        record.release()
        return chunks.toByteArray()
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        const val MIN_BUFFER_BYTES = 4 * 1024
        const val READ_BUFFER_BYTES = 4 * 1024
    }
}
