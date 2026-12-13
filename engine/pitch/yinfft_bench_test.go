package pitch

import (
	"math"
	"math/rand"
	"testing"
)

// TestYinfftVsHandwritten 对比 go-yinfft（专业库）与自研 YIN 在复杂信号下的精度。
// 复杂信号 = 基频 + 谐波 + 加性噪声 + 轻微频率扰动，更接近真实人声。
func TestYinfftVsHandwritten(t *testing.T) {
	const sampleRate = 44100
	const frameSize = 8192

	// 用固定种子保证可复现。
	rng := rand.New(rand.NewSource(42))

	// 七个标准音，加入谐波与噪声后检测。
	testFreqs := []float64{261.63, 293.66, 329.63, 349.23, 392.00, 440.00, 493.88}

	yd, err := newYinfftDetector(sampleRate, frameSize)
	if err != nil {
		t.Fatalf("创建 go-yinfft 失败: %v", err)
	}

	for _, f0 := range testFreqs {
		frame := make([]float32, frameSize)
		for i := 0; i < frameSize; i++ {
			tt := float64(i) / sampleRate
			// 基频 + 2~5 次谐波（模拟人声谐波结构，能量递减）
			v := math.Sin(2*math.Pi*f0*tt) +
				0.6*math.Sin(2*math.Pi*2*f0*tt) +
				0.4*math.Sin(2*math.Pi*3*f0*tt) +
				0.25*math.Sin(2*math.Pi*4*f0*tt) +
				0.15*math.Sin(2*math.Pi*5*f0*tt)
			// 加性噪声（信噪比约 20dB）
			v += 0.1 * (rng.Float64()*2 - 1)
			frame[i] = float32(v)
		}

		// go-yinfft
		fYinfft, conf := yd.detect(frame)
		// 自研 YIN
		fYin := yinPitch(frame, sampleRate, defaultYinThreshold)

		centsYinfft := 1200 * math.Log2(fYinfft/f0)
		t.Logf("f0=%.2fHz | go-yinfft=%.2fHz(%.2f cents, conf=%.2f) | 自研YIN=%.2fHz(%.2f cents)",
			f0, fYinfft, centsYinfft, conf, fYin, 1200*math.Log2(fYin/f0))

		// 断言：go-yinfft 在该复杂信号下误差 < 30 音分（允许噪声带来的偏差）。
		if math.Abs(centsYinfft) > 30 {
			t.Errorf("go-yinfft 对 %.2fHz 误差 %.2f cents，超过 30", f0, centsYinfft)
		}
	}
}
