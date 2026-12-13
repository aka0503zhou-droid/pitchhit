package pitch

import (
	"github.com/FreibergVlad/go-yinfft"
)

// PitchDetector 音高检测器。配置在创建后不可变，Process 方法可并发调用。
// 核心算法采用 go-yinfft（专业 YIN-FFT 频域音高检测，源自 Essentia 库），
// 并辅以自相关交叉验证消除倍频（八度）错误。
type PitchDetector struct {
	sampleRate  int
	frameSize   int
	energyGate  float64 // 能量门限，低于此 RMS 判为静音
	yinfft      *yinfftDetector
	hasYinfft   bool
}

// DetectorConfig 检测器配置。
type DetectorConfig struct {
	SampleRate int     // 采样率，默认 44100
	FrameSize  int     // 帧长，默认 8192（go-yinfft 要求 2 的幂）
	EnergyGate float64 // 静音门限 RMS，默认 0.01
}

// NewDetector 创建检测器。
func NewDetector(cfg DetectorConfig) *PitchDetector {
	if cfg.SampleRate <= 0 {
		cfg.SampleRate = 44100
	}
	if cfg.FrameSize <= 0 {
		cfg.FrameSize = 8192
	}
	if cfg.EnergyGate <= 0 {
		cfg.EnergyGate = 0.01
	}

	d := &PitchDetector{
		sampleRate: cfg.SampleRate,
		frameSize:  cfg.FrameSize,
		energyGate: cfg.EnergyGate,
	}

	// 初始化 go-yinfft（若帧长或采样率不合法则降级为自研 YIN）。
	if yd, err := newYinfftDetector(float64(cfg.SampleRate), cfg.FrameSize); err == nil {
		d.yinfft = yd
		d.hasYinfft = true
	}
	return d
}

// Process 对单帧 PCM 提取音高。frame 长度应等于 FrameSize。
// 返回 Result；若为静音/噪声，Frequency 为 0。
func (d *PitchDetector) Process(frame []float32) Result {
	if len(frame) == 0 {
		return Result{}
	}
	// 静音检测：能量低于门限直接返回无音高。
	if rms(frame) < d.energyGate {
		return Result{}
	}

	var freq float64
	if d.hasYinfft {
		// 主算法：go-yinfft
		fYinfft, confidence := d.yinfft.detect(frame)
		// 置信度过低视为不可靠。
		if confidence < 0.3 {
			freq = 0
		} else {
			// 自相关交叉验证，消除倍频错误。
			fAuto := autocorrPitch(frame, d.sampleRate)
			freq = d.fuse(fYinfft, fAuto)
		}
	} else {
		// 降级：自研 YIN。
		fYin := yinPitch(frame, d.sampleRate, defaultYinThreshold)
		fAuto := autocorrPitch(frame, d.sampleRate)
		freq = d.fuse(fYin, fAuto)
	}

	if freq <= 0 {
		return Result{}
	}

	// 频率范围硬校验：超出人声有效范围的结果（可能是倍频折叠）直接丢弃。
	// 人声基频范围约 60~1500Hz（男低音到女高音/童声）。
	if freq < minFreq || freq > maxFreq {
		return Result{}
	}

	noteIndex, octave, cents := FrequencyToNote(freq)
	return Result{
		Frequency: freq,
		NoteIndex: noteIndex,
		Octave:    octave,
		Cents:     cents,
		NoteName:  FormatNoteName(noteIndex, octave),
	}
}

// fuse 融合主算法与自相关结果，消除倍频（八度）错误。
// 规则：若自相关检测到的基频约为主算法的 2 倍（或 1/2），说明发生了倍频歧义，
// 取两者中更低频率（更可能为真实基频）。
func (d *PitchDetector) fuse(fMain, fAuto float64) float64 {
	switch {
	case fMain <= 0 && fAuto <= 0:
		return 0
	case fMain <= 0:
		return fAuto
	case fAuto <= 0:
		return fMain
	}

	ratio := fMain / fAuto
	// 接近 2：主算法取到了倍频，用自相关（更低）。
	if ratio > 1.8 && ratio < 2.2 {
		return fAuto
	}
	// 接近 0.5：自相关取到了倍频，用主算法（更低）。
	if ratio > 0.45 && ratio < 0.55 {
		return fMain
	}
	// 基本一致：取主算法（精度更高）。
	return fMain
}

// ensure 保持 go-yinfft 导入（避免未使用）。
var _ = yinfft.New
