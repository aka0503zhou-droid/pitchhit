package com.pitchhit.app.diag

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pitchhit.app.audio.AudioRecorder
import com.pitchhit.app.audio.PcmConvert
import com.pitchhit.app.audio.ToneGenerator
import com.pitchhit.app.audio.ToneWaveform
import com.pitchhit.app.audio.Waveform
import bridge.Bridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 页内自检 ViewModel：把「核心功能到底哪一环坏了」拆成三项可独立验证的检查。
 *
 * - 引擎：用合成 440Hz 帧走真实 JNI，验证 .so 加载 + 算法正确（不依赖麦克风/扬声器）；
 * - 扬声器：直接播 440Hz，验证 AudioTrack 能出声；
 * - 麦克风：实时电平条 + 峰值，验证采集链路（权限、AudioRecord、能量门限）。
 */
class DiagnosticsViewModel(application: Application) : AndroidViewModel(application) {

    data class CheckResult(
        val ok: Boolean,
        val detail: String,
    )

    private val _engine = MutableStateFlow<CheckResult?>(null)
    val engine: StateFlow<CheckResult?> = _engine.asStateFlow()

    private val _speaker = MutableStateFlow<CheckResult?>(null)
    val speaker: StateFlow<CheckResult?> = _speaker.asStateFlow()

    private val _micResult = MutableStateFlow<CheckResult?>(null)
    val micResult: StateFlow<CheckResult?> = _micResult.asStateFlow()

    private val _micRms = MutableStateFlow(0f)
    val micRms: StateFlow<Float> = _micRms.asStateFlow()

    private val _micPeak = MutableStateFlow(0f)
    val micPeak: StateFlow<Float> = _micPeak.asStateFlow()

    private val _micActive = MutableStateFlow(false)
    val micActive: StateFlow<Boolean> = _micActive.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val recorder = AudioRecorder()
    private val toneGenerator = ToneGenerator()

    /** 自动自检：引擎 + 扬声器（麦克风需用户发声，单独手动检测）。 */
    fun runAutomatic() {
        if (_running.value) return
        _running.value = true
        viewModelScope.launch {
            runEngineCheck()
            runSpeakerCheck()
            _running.value = false
        }
    }

    /** 合成 440Hz 帧 → 真实 Bridge.processPCM → 校验识别结果。 */
    private suspend fun runEngineCheck() = withContext(Dispatchers.IO) {
        var handle = 0L
        try {
            Bridge.touch()
            handle = Bridge.newDetector(Bridge.DefaultSampleRate, Bridge.DefaultFrameSize)
            if (handle == 0L) {
                _engine.value = CheckResult(false, "无法创建检测器：原生库可能未加载")
                return@withContext
            }
            val pcm16 = ToneWaveform.generate(
                frequency = 440.0,
                sampleCount = Bridge.DefaultFrameSize.toInt(),
                sampleRate = Bridge.DefaultSampleRate.toInt(),
                waveform = Waveform.SINE,
            )
            val frame = PcmConvert.pcm16ToF32Bytes(DiagSignal.shortArrayToBytes(pcm16))
            val obj = JSONObject(Bridge.processPCM(handle, frame))
            if (obj.has("error")) {
                _engine.value = CheckResult(false, "引擎返回错误：${obj.optString("error")}")
                return@withContext
            }
            val freq = obj.optDouble("frequency", 0.0)
            val note = obj.optString("noteName", "--")
            val ok = freq in 430.0..450.0
            _engine.value = CheckResult(
                ok = ok,
                detail = if (ok) "440Hz 正弦 → 识别 $note / ${"%.1f".format(freq)}Hz" else
                    "440Hz 正弦 → 识别 ${"%.1f".format(freq)}Hz（应在 430~450）",
            )
        } catch (e: Throwable) {
            _engine.value = CheckResult(false, "引擎异常：${e.message ?: e.javaClass.simpleName}")
        } finally {
            if (handle != 0L) {
                try { Bridge.freeDetector(handle) } catch (_: Throwable) {}
            }
        }
    }

    /** 播放 600ms 440Hz，返回底层播放是否成功。 */
    private suspend fun runSpeakerCheck() = withContext(Dispatchers.IO) {
        val ok = try {
            toneGenerator.playTone(440.0, 600, Waveform.SINE)
        } catch (e: Throwable) {
            _speaker.value = CheckResult(false, "播放异常：${e.message ?: e.javaClass.simpleName}")
            return@withContext
        }
        _speaker.value = if (ok) {
            CheckResult(true, "440Hz 已播放 600ms，应能听到纯音")
        } else {
            CheckResult(false, toneGenerator.lastError ?: "AudioTrack 写入失败")
        }
    }

    /** 开始麦克风检测：实时刷新电平；用户对着说话，峰值应明显大于静音。 */
    fun startMicCheck() {
        if (_micActive.value) return
        val granted = ContextCompat.checkSelfPermission(
            getApplication<Application>(),
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            _micResult.value = CheckResult(false, "没有录音权限，请先在设置中允许")
            return
        }
        _micRms.value = 0f
        _micPeak.value = 0f
        _micResult.value = null
        recorder.start(
            onFrame = { bytes ->
                val rms = DiagSignal.rmsOfF32Bytes(bytes)
                _micRms.value = rms
                val peak = _micPeak.value
                if (rms > peak) _micPeak.value = rms
            },
            onError = { msg ->
                _micActive.value = false
                _micResult.value = CheckResult(false, msg)
            },
        )
        _micActive.value = recorder.isRecording()
        if (!_micActive.value && _micResult.value == null) {
            _micResult.value = CheckResult(false, "麦克风未能启动")
        }
    }

    /** 停止麦克风检测并根据峰值判定。阈值与主链路能量门限一致（0.01）。 */
    fun stopMicCheck() {
        recorder.stop()
        _micActive.value = false
        val peak = _micPeak.value
        _micResult.value = if (peak >= 0.01f) {
            CheckResult(true, "峰值电平 ${"%.3f".format(peak)}，麦克风采集正常")
        } else {
            CheckResult(false, "峰值电平 ${"%.3f".format(peak)}，未收到有效声音（请对着麦克风说话）")
        }
    }

    override fun onCleared() {
        recorder.stop()
        try { toneGenerator.stop() } catch (_: Throwable) {}
        super.onCleared()
    }
}
