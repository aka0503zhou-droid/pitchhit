package com.pitchhit.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock

/**
 * 标准音播放器：用 [AudioTrack] 播放由 [ToneWaveform] 生成的 PCM。
 *
 * 设计要点：
 *   - 采样率 44100 Hz、单声道、PCM 16-bit；
 *   - 使用 **MODE_STREAM** 而非 MODE_STATIC：MODE_STATIC 要求 buffer 恰好容纳全部数据、
 *     且 play() 时序敏感，实测在部分机型上完全不出声；MODE_STREAM 逐块写入兼容性更好；
 *   - 失败时通过 [lastError] 暴露原因并返回 false，**绝不静默失败**——静默会让用户
 *     只感知到「点了没反应」，无法判断是音量、权限还是实现问题；
 *   - [playTone] 为阻塞调用，须由调用方放在后台线程；
 *   - [stop] 通过 volatile 标志 + 主动 stop 当前 track 实现跨线程中断。
 */
class ToneGenerator(
    private val sampleRate: Int = 44100,
) : ToneSink {

    /** 当前正在播放的 track，供 [stop] 跨线程中断。 */
    @Volatile
    private var activeTrack: AudioTrack? = null

    /** 停止请求标志。 */
    @Volatile
    private var stopRequested = false

    /** 最近一次播放失败的原因；成功时为 null。 */
    @Volatile
    override var lastError: String? = null
        private set

    /**
     * 播放一个指定频率、时长、音色的标准音（阻塞调用）。
     *
     * @return true 表示已成功播放；false 表示失败，原因见 [lastError]
     */
    override fun playTone(frequency: Double, durationMs: Int, waveform: Waveform): Boolean {
        lastError = null
        if (frequency <= 0.0) {
            lastError = "频率非法（$frequency Hz）"
            return false
        }
        if (durationMs <= 0) {
            lastError = "时长非法（${durationMs}ms）"
            return false
        }

        val sampleCount = (sampleRate.toLong() * durationMs / 1000L).toInt()
        val pcm = ToneWaveform.generate(frequency, sampleCount, sampleRate, waveform)
        if (pcm.isEmpty()) {
            lastError = "PCM 生成失败（频率 $frequency Hz，${durationMs}ms）"
            return false
        }

        stopRequested = false
        val track = createTrack(pcm.size * 2) ?: return false

        activeTrack = track
        try {
            track.play()

            // 分块写入，避免一次性大 buffer 在部分机型上阻塞。
            var offset = 0
            val chunk = 4096
            while (offset < pcm.size && !stopRequested) {
                val toWrite = minOf(chunk, pcm.size - offset)
                val written = track.write(pcm, offset, toWrite)
                if (written <= 0) {
                    lastError = "写入音频数据失败（返回 $written）"
                    return false
                }
                offset += written
            }

            // 等待播完：用 playbackHeadPosition（已播帧数）判断，而不是 playState。
            // MODE_STREAM 播完缓冲区后 playState 不会自动变 STOPPED，用 playState 判断
            // 必然等满「时长 + 余量」，表现为试听慢半拍（历史缺陷 D11）。
            // 单声道 16bit 下 1 样本 = 1 帧，offset 即已写帧数。
            // 保留 deadline 兜底，避免个别机型 head 不推进导致死等。
            val framesWritten = offset
            val deadline = SystemClock.elapsedRealtime() + durationMs + 500L
            while (!stopRequested && SystemClock.elapsedRealtime() < deadline) {
                if (track.playbackHeadPosition >= framesWritten) break
                try {
                    Thread.sleep(10)
                } catch (_: InterruptedException) {
                    break
                }
            }
            return lastError == null
        } catch (e: Throwable) {
            lastError = "播放异常：${e.message ?: e.javaClass.simpleName}"
            return false
        } finally {
            activeTrack = null
            try {
                track.stop()
            } catch (_: Exception) {
                // 已停止/释放，忽略
            }
            // 极端情况下 stop() 已释放同一 track，这里必须吞掉 IllegalStateException，
            // 否则未捕获异常会直接杀掉 App（历史页播放闪退的潜在来源之一）。
            try {
                track.release()
            } catch (_: Exception) {
            }
        }
    }

    /** 中断当前正在播放的音。可在任意线程调用。 */
    override fun stop() {
        stopRequested = true
        activeTrack?.let { track ->
            try {
                track.stop()
            } catch (_: Exception) {
                // 忽略
            }
        }
    }

    /**
     * 创建 MODE_STREAM 的 [AudioTrack]。
     *
     * bufferSize 取 minBufferSize 与数据长度（上限 4 倍）的较大者，兼顾时延与写入阻塞。
     */
    private fun createTrack(dataBytes: Int): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            lastError = "设备不支持 44.1kHz 单声道 PCM 输出"
            return null
        }
        val bufferSizeBytes = maxOf(minBuf, dataBytes.coerceAtMost(minBuf * 4))

        val track = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufferSizeBytes)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSizeBytes,
                    AudioTrack.MODE_STREAM,
                )
            }
        } catch (e: Throwable) {
            lastError = "AudioTrack 创建失败：${e.message ?: e.javaClass.simpleName}"
            return null
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            val s = track.state
            track.release()
            lastError = "AudioTrack 初始化失败（state=$s）"
            return null
        }
        track.setVolume(1.0f)
        return track
    }
}
