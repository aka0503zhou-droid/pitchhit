package com.pitchhit.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/**
 * 音频采集器：用 AudioRecord 在独立线程采集麦克风 PCM 数据。
 *
 * 参数与 Go 引擎对齐：
 *   - 采样率 44100 Hz
 *   - 单声道 MONO
 *   - PCM 16-bit（引擎内部会转为 float32）
 *   - 帧长 8192（与 go-yinfft 的 FFT 窗口一致）
 */
class AudioRecorder(
    private val sampleRate: Int = 44100,
    private val frameSize: Int = 8192,
) {
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null

    @Volatile
    private var isRecording = false

    /**
     * 开始采集。
     * @param onFrame 每采集满一帧 PCM（float32 小端字节）回调一次，运行在采集线程。
     * @param onError 采集出错回调。
     */
    @SuppressLint("MissingPermission")
    fun start(onFrame: (ByteArray) -> Unit, onError: (String) -> Unit) {
        if (isRecording) return

        // 上一轮采集线程可能仍在 read 中（stop 的 join 有超时）。必须等它真正释放
        // AudioRecord，否则两次 start 会同时占用麦克风，新实例初始化失败——而这条
        // 失败信息又会被上层覆盖，表现为「点了开始没反应、永远没有读数」。
        recordThread?.let { old ->
            try {
                old.join(1000)
            } catch (_: InterruptedException) {
            }
        }
        recordThread = null

        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufferSize = maxOf(minBuf, frameSize * 2) // 每帧 8192 采样 * 2 字节 = 16KB

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        } catch (e: Exception) {
            onError("麦克风初始化失败: ${e.message}")
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            onError("麦克风不可用")
            record.release()
            return
        }

        audioRecord = record
        isRecording = true

        recordThread = Thread {
            try {
                record.startRecording()
            } catch (e: Throwable) {
                // 旧实现未捕获：线程直接死亡，isRecording 仍为 true，界面一直显示
                // 「正在录音」却永远没有读数，且没有任何错误提示。
                isRecording = false
                onError("麦克风启动失败: ${e.message ?: e.javaClass.simpleName}")
                try {
                    record.release()
                } catch (_: Exception) {
                }
                return@Thread
            }

            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                isRecording = false
                onError("麦克风未进入录音状态（可能被其它应用占用）")
                try {
                    record.stop()
                } catch (_: Exception) {
                }
                record.release()
                return@Thread
            }

            val pcm16 = ByteArray(bufferSize)
            while (isRecording) {
                val read = try {
                    record.read(pcm16, 0, pcm16.size)
                } catch (e: Throwable) {
                    onError("麦克风读取异常: ${e.message ?: e.javaClass.simpleName}")
                    break
                }
                if (read > 0) {
                    // 累积到一帧（8192 采样 = 16384 字节）再回调。
                    // 简化：直接按 read 长度切帧，交由上层处理。
                    val frame = pcm16.copyOf(read)
                    // 转 float32 小端字节
                    onFrame(PcmConvert.pcm16ToF32Bytes(frame))
                } else if (read < 0) {
                    // ERROR_INVALID_OPERATION(-3) / ERROR_DEAD_OBJECT(-6) 等：
                    // 旧实现静默忽略，循环会 100% CPU 空转且用户毫无感知。
                    onError("麦克风读取失败（错误码 $read），请重新开始练习")
                    break
                }
            }
            isRecording = false
            try {
                record.stop()
            } catch (_: Exception) {
            }
            record.release()
        }.apply {
            name = "AudioRecorder"
            isDaemon = true
            start()
        }
    }

    fun stop() {
        isRecording = false
        recordThread?.let { thread ->
            try {
                thread.join(500)
            } catch (_: InterruptedException) {
            }
        }
        recordThread = null
        audioRecord = null
    }

    fun isRecording(): Boolean = isRecording
}
