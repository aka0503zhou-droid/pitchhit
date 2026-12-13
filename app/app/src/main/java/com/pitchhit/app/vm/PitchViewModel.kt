package com.pitchhit.app.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.pitchhit.app.achievement.Achievement
import com.pitchhit.app.achievement.AchievementManager
import com.pitchhit.app.achievement.GameEvent
import com.pitchhit.app.audio.AudioRecorder
import com.pitchhit.app.audio.StandardTonePlayer
import com.pitchhit.app.history.HistoryManager
import com.pitchhit.app.level.Level
import com.pitchhit.app.level.findLevel
import bridge.Bridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * 音准训练主 ViewModel。
 *
 * 在 M1~M3 的「实时显示音高」基础上，M4 引入了游戏化判定状态机：
 *   - 离散判定事件：命中（完美/音准/合格）与脱靶；
 *   - 连击 Combo、得分、生命值；
 *   - 防抖：音高需稳定进入判定区一段时间才计一次判定，避免逐帧抖动。
 */
class PitchViewModel(application: Application) : AndroidViewModel(application) {

    // 判定等级（游戏化四态 + 非检测态）
    enum class Grade {
        PERFECT,  // 完美（|cents| <= 5）
        ON_PITCH, // 音准（5 < |cents| <= 25）
        CLOSE,    // 合格（25 < |cents| <= 50）
        OFF,      // 偏高/偏低（|cents| > 50）
        SILENT,   // 未检测到音高
    }

    // 完整 UI 状态
    data class PitchState(
        val frequency: Double = 0.0,
        val noteName: String = "--",
        val cents: Double = 0.0,
        val grade: Grade = Grade.SILENT,
        val verdictText: String = "待发声",
        val isRecording: Boolean = false,
        val engineReady: Boolean = false,   // 原生引擎是否可用，决定「开始练习」按钮状态
        val error: String? = null,
        // 游戏化状态
        val combo: Int = 0,           // 当前连击
        val maxCombo: Int = 0,        // 本局最大连击
        val score: Int = 0,           // 本局得分
        val lives: Int = 3,           // 生命值
        val lastGain: Int = 0,        // 最近一次命中得分（用于弹字动画）
        val comboBroken: Boolean = false, // 连击刚断裂（用于碎屏动效）
        // 成就
        val newAchievements: List<String> = emptyList(), // 刚解锁的成就名（用于弹横幅）
        // 关卡模式
        val levelName: String? = null,      // 当前关卡名（null=自由练习）
        val levelId: Int = 0,               // 当前关卡 id（0=自由练习）
        val levelProgress: Int = 0,         // 已唱准的音数
        val levelTotal: Int = 0,            // 关卡总音数
        val levelCompleted: Boolean = false, // 关卡是否已通关
        val levelStars: Int = 0,             // 本关本局星级（0=未通关）
        val octaveOffset: Int = 0,           // 相对目标音的八度差（-1=低八度，+1=高八度）
        val micHint: String? = null,         // 麦克风无信号提示（长时间静音时出现）
        val targetNoteName: String = "--",   // 目标标准音音名（如 C4），与实唱音名对照
        // 发声时长引导：明确告诉用户「唱多久才会判定」，避免只看到读数不变而困惑
        val holdProgress: Float = 0f,        // 0~1，已稳定帧数 / 所需帧数
        val holdMillis: Int = 0,             // 已稳定保持毫秒数（封顶 requiredHoldMillis）
        val requiredHoldMillis: Int = JudgeStateMachine.DEFAULT_REQUIRED_FRAMES * JudgeStateMachine.HOP_MILLIS,
        val holdCompleted: Boolean = false,  // 当前这段音已完成判定（进度满）
        // 仪表专用音分：3 帧中值去尖峰后的显示值。判定仍用原始 cents，
        // 这样「光箭不抖」与「判定准确」互不牺牲。
        val arrowCents: Double = 0.0,
        // 是否已有可信读数：决定光箭是否出现在音轨上（静音时不该假装自己在 0 音分）
        val hasReading: Boolean = false,
    )

    private val _pitchState = MutableStateFlow(PitchState())
    val pitchState: StateFlow<PitchState> = _pitchState.asStateFlow()

    // 目标唱名 / 调性 / 八度
    private val _targetSolfege = MutableStateFlow("do")
    val targetSolfege: StateFlow<String> = _targetSolfege.asStateFlow()

    private val _keyRoot = MutableStateFlow(0)
    val keyRoot: StateFlow<Int> = _keyRoot.asStateFlow()

    private val _targetOctave = MutableStateFlow(4)
    val targetOctave: StateFlow<Int> = _targetOctave.asStateFlow()

    private val recorder = AudioRecorder()
    private var detectorHandle: Long = 0
    private var detectorInited = false
    // 滑动窗口切分器：窗口 8192 采样（精度），hop 4096 采样 ≈93ms（跟手）。
    // 抽成可单测的纯组件，避免「窗口切错 → 完全没读数」这类只能在真机上撞见的问题。
    private val slicer = PitchWindowSlicer(windowBytes = Bridge.DefaultFrameSize.toInt() * 4)

    // 成就管理器 + 标准音播放器（集成 agent 产出模块）
    private val achievementManager: AchievementManager = AchievementManager.get(application)
    // 播放失败时把原因暴露到 UI，避免「点了试听没声音却毫无提示」
    private val tonePlayer: StandardTonePlayer = StandardTonePlayer(
        onError = { msg -> _pitchState.value = _pitchState.value.copy(error = msg) },
    )
    private val historyManager: HistoryManager = HistoryManager.get(application)

    // 本局唱准的音阶序列（用于「音阶大师」成就）
    private val sangSolfeges = mutableListOf<String>()

    // ---- 本局结算 ----
    // 本局逐音判定（仅内存），停止练习时汇总为 SessionSummary。
    private val sessionTrials = mutableListOf<SessionTrial>()

    private val _sessionSummary = MutableStateFlow<SessionSummary?>(null)
    val sessionSummary: StateFlow<SessionSummary?> = _sessionSummary.asStateFlow()

    /** 关闭结算页。 */
    fun dismissSummary() {
        _sessionSummary.value = null
    }

    // ---- 关卡模式状态 ----
    private var currentLevel: Level? = null
    private var levelIndex = 0 // 当前关卡进度（已唱准的音数）

    // ---- 判定状态机 ----
    // 连续 6 个 hop（6 × 93ms = 558ms ≈ 0.6 秒）稳定才计一次判定；
    // 静音/换状态清零，触发后上锁防重复。
    // 喂进去的不是细分等级而是 JudgementBucket：完美与音准同属「命中」，
    // 二者之间的颤音抖动不再打断保持（否则唱得好却不判定，见 JudgementBucket 注释）。
    private val judge = JudgeStateMachine<JudgementBucket>(
        requiredFrames = JudgeStateMachine.DEFAULT_REQUIRED_FRAMES,
        isSilent = { it == JudgementBucket.SILENT },
    )
    private var combo = 0
    private var maxCombo = 0
    private var score = 0
    private var lives = 3
    private var missProtectLeft = 2 // 新手保护：前 2 次脱靶不扣生命

    // 连续静音次数计数：用于「麦克风无信号」提示。
    // 每 hop 约 93ms（4096 采样 @44.1kHz），30 个 hop 约 2.8 秒，与文案「约 3 秒」一致。
    private var silentFrames = 0
    private val silentFramesForHint = 30

    // ---- 显示（只影响仪表，不影响判定）----
    // 中值去尖峰：单帧倍频互串会让光箭瞬移几十音分，这是「浮动」里唯一该修的部分。
    // 刻意不做低通/惯性：用户明确反馈「加平滑后控制不住、跟不上声音」。
    private val smoother = CentsSmoother()

    // 播放标准音期间丢帧的边沿标记：进入/退出抑制窗口时各做一次清理。
    private var suppressingCapture = false

    init {
        initDetector()
    }

    private fun initDetector() {
        try {
            Bridge.touch()
            detectorHandle = Bridge.newDetector(
                Bridge.DefaultSampleRate,
                Bridge.DefaultFrameSize,
            )
            detectorInited = detectorHandle != 0L
        } catch (e: Throwable) {
            detectorInited = false
            _pitchState.value = _pitchState.value.copy(error = "引擎初始化失败: ${e.message}")
        }
        // 按钮状态必须跟着引擎可用性走，否则用户点了「开始练习」只会得到沉默。
        _pitchState.value = _pitchState.value.copy(engineReady = detectorInited)
    }

    fun toggleRecording() {
        if (_pitchState.value.isRecording) stopRecording() else startRecording()
    }

    fun startRecording() {
        if (_pitchState.value.isRecording) return
        if (!detectorInited) initDetector()
        slicer.reset()
        resetGame()

        // 引擎不可用时立即告知，否则用户只会看到「一直待发声/未检测到音高」。
        if (!detectorInited) {
            _pitchState.value = _pitchState.value.copy(error = "音高引擎未初始化（原生库加载失败），无法识别音高")
            return
        }

        recorder.start(
            onFrame = { f32Bytes -> processFrame(f32Bytes) },
            // 采集侧报错意味着采集已经停止，界面状态必须同步，否则按钮仍显示「停止练习」。
            onError = { msg ->
                _pitchState.value = _pitchState.value.copy(error = msg, isRecording = false)
            },
        )
        // 采集失败时 recorder.start 内部已同步回调 onError；此处必须尊重其结果，
        // 否则会把错误覆盖成 null（历史缺陷：麦克风初始化失败后界面仍显示「正在录音」）。
        val started = recorder.isRecording()
        _pitchState.value = _pitchState.value.copy(isRecording = started)
        if (!started) return

        // 触发登录练习成就（默认按 1 天，连续天数由后续持久化完善）
        // 必须走 reportAchievements，否则解锁了却没有任何 UI 反馈。
        reportAchievements(listOf(GameEvent.OnDailyLogin(1)))

        // 播放目标标准音提示，引导用户（内含媒体音量检查与失败上报）
        playTargetTone()
    }

    fun stopRecording() {
        recorder.stop()
        // 停止练习时若标准音还在响，一起收掉：否则点了「停止」按钮，
        // 手机还在「嘟——」，用户会以为按钮没生效。
        tonePlayer.stop()
        _pitchState.value = _pitchState.value.copy(isRecording = false, micHint = null)
        silentFrames = 0

        // 一局结束，上报练习完成事件（含本局战绩与唱准序列）。
        // 此前直接调 checkAndUnlock，结算时解锁的成就完全没有 UI 反馈。
        reportAchievements(
            listOf(
                GameEvent.OnPracticeComplete(
                    maxCombo = maxCombo,
                    score = score,
                    sangSolfeges = sangSolfeges.toList(),
                )
            )
        )

        // 生成结算摘要（无有效判定时不弹窗，避免空白结算页）
        _sessionSummary.value = SessionSummary.build(
            trials = sessionTrials.toList(),
            score = score,
            maxCombo = maxCombo,
            levelName = currentLevel?.name,
            levelCompleted = _pitchState.value.levelCompleted,
            levelStars = _pitchState.value.levelStars,
        )
    }

    /**
     * 离开练习页时暂停采集（不结束本局、不弹结算）。
     *
     * 为什么必须有：ViewModel 是 Activity 作用域的，切换到「关卡/成就/记录/自检」时
     * Compose 只是不再渲染 PitchScreen，**采集与判定仍在后台跑**。后果有三：
     *   1. 用户在看记录时随手哼一声，会被判分、扣生命、写进历史；
     *   2. 麦克风长开，状态栏录音指示一直亮着，既不省电也让人不放心；
     *   3. 自检页要独占麦克风，主录音不释放会直接导致「麦克风自检失败」。
     * 因此导航离开练习页一律先暂停采集。
     */
    fun pauseRecording() {
        if (!_pitchState.value.isRecording) return
        recorder.stop()
        tonePlayer.stop()
        judge.reset()
        smoother.reset()
        suppressingCapture = false
        silentFrames = 0
        _pitchState.value = _pitchState.value.copy(
            isRecording = false,
            micHint = null,
            holdProgress = 0f,
            holdMillis = 0,
            holdCompleted = false,
        )
    }

    private fun resetGame() {
        combo = 0; maxCombo = 0; score = 0; lives = 3; missProtectLeft = 2
        judge.reset()
        smoother.reset()
        suppressingCapture = false
        sangSolfeges.clear()
        sessionTrials.clear()
        silentFrames = 0
        _sessionSummary.value = null
        // 关卡模式：重新开始本关，进度归零
        if (currentLevel != null) {
            levelIndex = 0
            if (currentLevel!!.solfege.isNotEmpty()) {
                setTargetSolfege(currentLevel!!.solfege[0])
                setTargetOctave(currentLevel!!.octaveAt(0))
            }
        }
        _pitchState.value = PitchState(
            // 保留引擎可用性：不能因为重新开局就把按钮打回「引擎未就绪」
            engineReady = detectorInited,
            levelName = currentLevel?.name,
            levelId = currentLevel?.id ?: 0,
            levelProgress = 0,
            levelTotal = currentLevel?.solfege?.size ?: 0,
            requiredHoldMillis = judge.requiredMillis,
        )
    }

    /**
     * 播放目标音标准音提示（供 UI 手动触发）。
     *
     * 播放前检查媒体音量：音量为 0 时用户听不到任何声音，必须明确告知，
     * 否则会误判为「试听功能坏了」。
     */
    fun playTargetTone() {
        // 清掉上一次的播放类错误，避免残留提示
        if (_pitchState.value.error?.contains("媒体音量") == true ||
            _pitchState.value.error?.contains("标准音") == true ||
            _pitchState.value.error?.contains("AudioTrack") == true
        ) {
            _pitchState.value = _pitchState.value.copy(error = null)
        }

        val am = getApplication<android.app.Application>()
            .getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
        if (am != null && am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0) {
            _pitchState.value = _pitchState.value.copy(
                error = "媒体音量为 0，听不到标准音，请先用音量键调高",
            )
            return
        }

        tonePlayer.playSolfege(_targetSolfege.value, _keyRoot.value, _targetOctave.value)
    }

    /**
     * 加载关卡，进入「关卡闯关模式」。
     * 会设置目标音序列、调性、八度，并将进度归零。
     */
    fun loadLevel(levelId: Int) {
        val level = findLevel(levelId) ?: return
        currentLevel = level
        levelIndex = 0

        // 设置关卡的目标音（第一个音）、调性、八度
        if (level.solfege.isNotEmpty()) {
            setTargetSolfege(level.solfege[0])
        }
        setKeyRoot(level.keyRoot)
        setTargetOctave(level.octaveAt(0))

        _pitchState.value = _pitchState.value.copy(
            levelName = level.name,
            levelId = level.id,
            levelProgress = 0,
            levelTotal = level.solfege.size,
            levelCompleted = false,
            levelStars = 0,
        )

        // 播放关卡音序列引导（do-re-mi...）
        tonePlayer.playSolfegeSequence(level.solfege, level.keyRoot, level.octave)
    }

    /**
     * 退出关卡模式，回到自由练习。
     */
    fun exitLevel() {
        currentLevel = null
        levelIndex = 0
        _pitchState.value = _pitchState.value.copy(
            levelName = null,
            levelId = 0,
            levelProgress = 0,
            levelTotal = 0,
            levelCompleted = false,
            levelStars = 0,
        )
    }

    /**
     * 关卡模式下，唱准当前音后推进到下一个音。
     * 由 [onHit] 调用。
     */
    private fun advanceLevel() {
        val level = currentLevel ?: return
        levelIndex++
        val total = level.solfege.size

        if (levelIndex >= total) {
            // 关卡通关：按本局准确率评星（3 星≥90%，2 星≥70%，否则 1 星）
            val judged = sessionTrials.size
            val hits = sessionTrials.count { it.hit }
            val ratio = if (judged > 0) hits.toDouble() / judged else 1.0
            val stars = when {
                ratio >= 0.9 -> 3
                ratio >= 0.7 -> 2
                else -> 1
            }
            _pitchState.value = _pitchState.value.copy(
                levelProgress = total,
                levelCompleted = true,
                levelStars = stars,
            )
            // 上报关卡完成事件（同样要有 UI 反馈）
            reportAchievements(
                listOf(
                    GameEvent.OnLevelComplete(
                        keyRoot = level.keyRoot,
                        zeroMiss = maxCombo >= total,
                        threeStars = stars >= 3,
                    )
                )
            )
        } else {
            // 推进到下一个音。
            // 顺序很重要：先让播放器进入「出声窗口」（同步置位抑制标志），
            // 再切目标音。否则在切目标到真正出声之间的几帧里，用户还在拖着的
            // 上一个音会被按新目标判定，直接判成脱靶扣分——这是「唱准了还掉血」的来源。
            tonePlayer.playSolfege(level.solfege[levelIndex], level.keyRoot, level.octaveAt(levelIndex))
            setTargetSolfege(level.solfege[levelIndex])
            setTargetOctave(level.octaveAt(levelIndex))
            _pitchState.value = _pitchState.value.copy(levelProgress = levelIndex)
        }
    }

    /** 只在错误文案变化时写入状态，避免逐帧刷新引发无意义重组。 */
    private fun reportError(msg: String) {
        if (_pitchState.value.error != msg) {
            _pitchState.value = _pitchState.value.copy(error = msg)
        }
    }

    /**
     * 记录一次「未检测到音高」的帧。
     *
     * 连续静音超过阈值时给出麦克风提示：用户无法区分「麦克风没收到声音」和
     * 「我唱得不准」，若不提示，界面只有沉默的「待发声」，会被判定为 App 坏了。
     */
    private fun noteSilence() {
        if (!_pitchState.value.isRecording) return
        if (silentFrames < silentFramesForHint) silentFrames++
        if (silentFrames >= silentFramesForHint && _pitchState.value.micHint == null) {
            _pitchState.value = _pitchState.value.copy(
                micHint = "连续约 3 秒未检测到声音：请确认麦克风未被遮挡、嘴靠近手机、音量正常",
            )
        }
    }

    /** 检测到有效音高：复位静音计数并清除提示。 */
    private fun noteSound() {
        silentFrames = 0
        if (_pitchState.value.micHint != null) {
            _pitchState.value = _pitchState.value.copy(micHint = null)
        }
    }

    private fun processFrame(f32Bytes: ByteArray) {
        // 播放标准音期间（含点击瞬间的排队期与播完后的尾音冷却）丢弃采集帧：
        // 否则麦克风会把标准音当成「用户唱对了」，每局开始与每个关卡音都会白送一次完美命中；
        // 更糟的是播完/尾音落进判定会让人声指针先跳到标准音再弹回 —— 这正是
        // 用户反馈「点音符之后浮动、找不准自己的音」的直接来源。
        if (tonePlayer.shouldSuppressCapture()) {
            if (!suppressingCapture) {
                // 进入抑制窗口：清掉缓冲里的旧帧，并把保持进度归零。
                // 不清理的话，恢复采集后的第一轮会把「播放前」的声音当成「现在的声音」，
                // 且 judge 里残留的稳定帧会让人一起声就立刻触发判定。
                suppressingCapture = true
                slicer.reset()
                judge.reset()
                smoother.reset()
                _pitchState.value = _pitchState.value.copy(
                    holdProgress = 0f,
                    holdMillis = 0,
                    holdCompleted = false,
                )
            }
            return
        }
        if (suppressingCapture) {
            // 退出抑制窗口：丢弃窗口内积压的音频，从「现在」重新开始算。
            suppressingCapture = false
            slicer.reset()
        }
        // 窗口 8192 采样（≈186ms，决定精度），每 4096 采样（≈93ms）出一次读数（决定跟手）。
        // 旧实现「分析一次吃掉整帧」等价于 hop = window，读数 186ms 才动一次，推声音像跳格。
        slicer.feed(f32Bytes) { window -> detectAndUpdate(window) }
    }

    private fun detectAndUpdate(frame: ByteArray) {
        // 句柄无效时 bridge 只会返回 {"error":"invalid handle"}，若不显式检查，
        // 表现就是「永远未检测到音高」且没有任何提示。
        if (!detectorInited || detectorHandle == 0L) {
            detectorInited = false
            _pitchState.value = _pitchState.value.copy(engineReady = false)
            reportError("音高引擎未初始化（原生库加载失败），无法识别音高")
            onGrade(Grade.SILENT, 0.0, "--", 0.0, "--", 0)
            return
        }
        try {
            val json = Bridge.processPCM(detectorHandle, frame)
            val obj = JSONObject(json)
            if (obj.has("error")) {
                reportError("识别引擎返回错误: ${obj.optString("error")}")
                onGrade(Grade.SILENT, 0.0, "--", 0.0, "--", 0)
                return
            }
            val freq = obj.optDouble("frequency", 0.0)

            if (freq <= 0.0 || !freq.isFinite()) {
                noteSilence()
                onGrade(Grade.SILENT, 0.0, "--", 0.0, "--", 0)
                return
            }
            noteSound()

            // 标准音频率与判定改为本地计算（纯 Kotlin），不再依赖 JNI：
            // 1) 消除「原生库异常 → 静默判不出结果」的故障面；
            // 2) 采用八度等价判定（见 PitchMath.foldToOctave），
            //    否则目标 C4 时男声唱 C3 会恒定 -1200 音分、永远判「偏低」。
            val targetFreq = PitchMath.standardFrequency(
                _keyRoot.value, _targetSolfege.value, _targetOctave.value,
            )
            if (targetFreq <= 0.0) {
                reportError("目标音配置非法：${_targetSolfege.value}")
                return
            }

            // 判定统一走 PitchMath.evaluate（与单元测试同一实现，避免逻辑漂移）。
            val eval = PitchMath.evaluate(freq, targetFreq)
            if (eval == null) {
                onGrade(Grade.SILENT, 0.0, "--", 0.0, "--", 0)
                return
            }
            val cents = eval.cents

            val grade = when (eval.gradeIndex) {
                0 -> Grade.PERFECT
                1 -> Grade.ON_PITCH
                2 -> Grade.CLOSE
                else -> Grade.OFF
            }

            val (tIdx, tOct, _) = PitchMath.noteOf(targetFreq)
            val targetNoteName = PitchMath.formatNoteName(tIdx, tOct)

            onGrade(
                grade = grade,
                freq = freq,
                noteName = obj.optString("noteName", "--"),
                cents = cents,
                targetNoteName = targetNoteName,
                octaveOffset = eval.octaveOffset,
                // 防抖按粗粒度桶走：完美/音准互跳不打断保持
                bucket = JudgementBucket.ofGradeIndex(eval.gradeIndex),
            )
        } catch (e: Throwable) {
            // 不要静默吞掉异常：把底层错误暴露到 UI，便于定位「没显示结果」问题。
            reportError("识别引擎异常: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * 判定状态机核心：基于当前帧的判定等级，做防抖与事件触发。
     */
    private fun onGrade(
        grade: Grade,
        freq: Double,
        noteName: String,
        cents: Double,
        targetNoteName: String = "--",
        octaveOffset: Int = 0,
        bucket: JudgementBucket = JudgementBucket.SILENT,
    ) {
        // 防抖 + 保持进度：静音清零、跨桶复位、触发上锁，全部由状态机计算。
        val tick = judge.tick(bucket)

        // 仪表显示值：非静音帧做中值+指数平滑（光箭不抖）；
        // 短暂静音保持上一位置（换气/辅音不让光箭甩回中心）；
        // 连续静音超过阈值才清空，表示「确实没在唱」。
        // 仪表显示值：只做中值去尖峰（见 CentsSmoother 注释），不加低通——
        // 低通会让光箭跟不上嘴，人就失去了「靠它把声音推到准位置」的手感。
        // 静音即归位：没在唱时不谎报位置（与最初手感好的那版一致）。
        val arrowCents = if (grade == Grade.SILENT) {
            smoother.reset()
            0.0
        } else {
            smoother.push(cents)
        }
        val hasReading = grade != Grade.SILENT

        // 实时更新音高读数（不等待防抖），同时把「还要唱多久」暴露给 UI
        _pitchState.value = _pitchState.value.copy(
            frequency = freq,
            noteName = noteName,
            cents = cents,
            grade = grade,
            verdictText = gradeText(grade),
            octaveOffset = octaveOffset,
            targetNoteName = targetNoteName,
            holdProgress = tick.holdProgress,
            holdMillis = tick.holdMillis,
            requiredHoldMillis = tick.requiredMillis,
            holdCompleted = tick.holdProgress >= 1f,
            arrowCents = arrowCents,
            hasReading = hasReading,
        )

        // 只有稳定足够帧数、且该等级尚未触发过，才触发离散判定事件
        if (!tick.shouldJudge) return

        when (grade) {
            Grade.PERFECT -> onHit(ScoringRule.PERFECT_GAIN, perfect = true)
            Grade.ON_PITCH -> onHit(ScoringRule.ON_PITCH_GAIN, perfect = false)
            Grade.CLOSE -> onClose()
            Grade.OFF -> onMiss()
            Grade.SILENT -> { /* 静音不触发 */ }
        }
        // 记录逐音历史（命中/合格/脱靶都记录，静音不记）
        if (grade != Grade.SILENT) {
            historyManager.add(
                historyManager.build(
                    targetNote = targetNoteName,
                    solfege = _targetSolfege.value,
                    freq = freq,
                    cents = cents,
                    verdict = gradeText(grade),
                )
            )
            // 同步记入本局统计样本（用于结算页的准确率与偏差定位）
            sessionTrials.add(
                SessionTrial(
                    solfege = _targetSolfege.value,
                    cents = cents,
                    hit = grade == Grade.PERFECT || grade == Grade.ON_PITCH,
                )
            )
        }
        // 触发锁已在 judge.tick() 内置位，等级变化时会由状态机自动解除
    }

    /** 命中（完美/音准）：加分 + 连击递增。 */
    private fun onHit(gain: Int, perfect: Boolean) {
        combo++
        if (combo > maxCombo) maxCombo = combo
        score += gain
        _pitchState.value = _pitchState.value.copy(
            combo = combo,
            maxCombo = maxCombo,
            score = score,
            lastGain = gain,
            comboBroken = false,
        )

        // 记录唱准的音（用于「音阶大师」）
        sangSolfeges.add(_targetSolfege.value)

        // 触发成就事件
        val events = mutableListOf<GameEvent>()
        if (perfect) events.add(GameEvent.OnPerfectHit)
        events.add(GameEvent.OnPitchHit(_targetSolfege.value))
        events.add(GameEvent.OnComboReached(combo))
        reportAchievements(events)

        // 关卡模式：命中当前音后推进
        if (currentLevel != null) {
            advanceLevel()
        }
    }

    /** 合格：连击保持，得分打折。 */
    private fun onClose() {
        score += ScoringRule.CLOSE_GAIN
        _pitchState.value = _pitchState.value.copy(
            score = score,
            lastGain = ScoringRule.CLOSE_GAIN,
            comboBroken = false,
        )
    }

    /** 脱靶：连击断裂 + 扣生命（新手保护前两次不扣）。 */
    private fun onMiss() {
        val broken = combo > 0
        combo = 0
        if (missProtectLeft > 0) {
            missProtectLeft--
        } else {
            lives--
        }
        _pitchState.value = _pitchState.value.copy(
            combo = 0,
            lives = lives,
            comboBroken = broken,
            lastGain = 0,
        )
    }

    /**
     * 上报游戏事件到成就系统，若有新解锁则更新 UI 状态（供弹横幅）。
     */
    private fun reportAchievements(events: List<GameEvent>) {
        val newUnlocks = mutableListOf<Achievement>()
        events.forEach { event ->
            newUnlocks.addAll(achievementManager.checkAndUnlock(event))
        }
        if (newUnlocks.isNotEmpty()) {
            _pitchState.value = _pitchState.value.copy(
                newAchievements = newUnlocks.map { it.name },
            )
        }
    }

    /** 关闭成就横幅。横幅必须能自动/手动消失，否则会一直挤占页面高度。 */
    fun dismissAchievements() {
        if (_pitchState.value.newAchievements.isNotEmpty()) {
            _pitchState.value = _pitchState.value.copy(newAchievements = emptyList())
        }
    }

    private fun gradeText(g: Grade): String = when (g) {
        Grade.PERFECT -> "完美"
        Grade.ON_PITCH -> "音准"
        Grade.CLOSE -> "合格"
        Grade.OFF -> "偏高/偏低"
        Grade.SILENT -> "未检测到音高"
    }

    // 切换目标音时清空保持状态：否则「上一个音刚判定完、新音仍是同一等级」
    // 会因为触发锁未解除而被漏判。静音帧虽也能解锁，但试听期间采集帧被丢弃，
    // 不能依赖它，必须显式重置。
    private fun resetHold() {
        judge.reset()
        // 换目标音 = 换了一条新的「零位」：旧读数属于上一个音，必须一起清掉，
        // 否则光箭会带着上一个音的偏差滑到新音上，看起来像「找不到我的音」。
        smoother.reset()
        _pitchState.value = _pitchState.value.copy(
            holdProgress = 0f,
            holdMillis = 0,
            holdCompleted = false,
            arrowCents = 0.0,
            hasReading = false,
        )
    }

    fun setTargetSolfege(s: String) { _targetSolfege.value = s; resetHold() }
    fun setKeyRoot(root: Int) { _keyRoot.value = root; resetHold() }
    fun setTargetOctave(octave: Int) { _targetOctave.value = octave; resetHold() }

    override fun onCleared() {
        stopRecording()
        tonePlayer.release()
        if (detectorInited) {
            try { Bridge.freeDetector(detectorHandle) } catch (_: Throwable) {}
        }
        super.onCleared()
    }
}
