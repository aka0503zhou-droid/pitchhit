package pitch

import (
	"github.com/FreibergVlad/go-yinfft"
)

// yinfftDetector 封装 go-yinfft（专业 YIN-FFT 频域音高检测库）。
// 该库源自权威 Essentia 库的 YinFFT 算法，MIT 许可。
type yinfftDetector struct {
	det *yinfft.PitchDetector
}

// newYinfftDetector 创建 go-yinfft 检测器。
// frameSize 需为 2 的幂（默认 8192），用于 FFT。
func newYinfftDetector(sampleRate float64, frameSize int) (*yinfftDetector, error) {
	params := yinfft.Params{
		FrameSize:         frameSize,
		SampleRate:        sampleRate,
		ShouldInterpolate: true,
		Tolerance:         1,
		WeightingType:     "CUSTOM",
		// 人声基频范围（男低音 ~60Hz 到女高音/童声 ~1200Hz）
		MinFrequency: 60,
		MaxFrequency: 1200,
	}
	det, err := yinfft.New(params)
	if err != nil {
		return nil, err
	}
	return &yinfftDetector{det: det}, nil
}

// detect 对单帧 float32 PCM 检测基频，返回频率与置信度（0~1）。
// frame 长度必须等于配置的 FrameSize。
func (y *yinfftDetector) detect(frame []float32) (freq, confidence float64) {
	// go-yinfft 要求 []float64 输入。
	buf := make([]float64, len(frame))
	for i, v := range frame {
		buf[i] = float64(v)
	}
	freq, confidence, err := y.det.DetectFromFrame(buf)
	if err != nil {
		return 0, 0
	}
	return freq, confidence
}
