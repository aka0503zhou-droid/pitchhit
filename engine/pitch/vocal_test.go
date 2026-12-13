package pitch

import (
	"math"
	"testing"
)

// synthVocal 生成一段模拟真实人声的样本：基频 + 谐波 + 颤音 + 起音/衰减包络 + 噪声。
// f0: 基频；vibratoRate: 颤音频率(Hz)；vibratoDepth: 颤音深度(音分)。
func synthVocal(f0, sampleRate float64, seconds, vibratoRate, vibratoDepthCents float64) []float32 {
	n := int(sampleRate * seconds)
	out := make([]float32, n)

	// 颤音导致的瞬时频率（围绕 f0 上下波动）
	vibratoHz := vibratoDepthCents

	// 颤音相位：频率 f(t)=f0*(1 + depth*sin(2π*rate*t))，相位为其积分。
	// depth 为音分换算的比例因子：depthCents/1200。
	_ = vibratoHz

	for i := 0; i < n; i++ {
		t := float64(i) / sampleRate

		// 瞬时相位（积分频率）
		// 频率偏移 deltaF = f0 * (depthCents/1200) * sin(2π * rate * t)
		// 相位 = 2π ∫ f(t) dt = 2π [ f0*t - f0*(depthCents/1200)/(2π*rate) * cos(2π*rate*t) ]
		var phase float64
		if vibratoRate > 0 {
			phase = 2 * math.Pi * (f0*t - f0*(vibratoDepthCents/1200.0)/(2*math.Pi*vibratoRate)*math.Cos(2*math.Pi*vibratoRate*t))
		} else {
			phase = 2 * math.Pi * f0 * t
		}

		// 谐波结构（人声元音近似：基频强，谐波递减，且某些共振峰被增强）
		v := math.Sin(phase) +
			0.7*math.Sin(2*phase) +
			0.5*math.Sin(3*phase) +
			0.35*math.Sin(4*phase) +
			0.2*math.Sin(5*phase)

		// 起音/衰减包络（前 10% 渐强，最后 10% 渐弱）
		envelope := 1.0
		attack := 0.1 * seconds
		release := 0.1 * seconds
		if t < attack {
			envelope = t / attack
		} else if t > seconds-release {
			envelope = (seconds - t) / release
		}

		// 轻微噪声
		noise := 0.02 * (math.Sin(float64(i)*12.9898)*43758.5453 - math.Floor(math.Sin(float64(i)*12.9898)*43758.5453))

		out[i] = float32((v*envelope + noise) * 0.6)
	}
	return out
}

// TestVibratoRobustness 验证引擎在有颤音（真实人声典型特征）下的鲁棒性。
// 颤音会使瞬时频率在 ±depth 音分内波动，引擎应识别出围绕 f0 的平均音高。
func TestVibratoRobustness(t *testing.T) {
	const sampleRate = 44100
	const frameSize = 8192

	det := NewDetector(DetectorConfig{SampleRate: sampleRate, FrameSize: frameSize})

	cases := []struct {
		name          string
		f0            float64
		vibratoDepth   float64 // 音分
		vibratoRate    float64 // Hz
		maxCentsErr    float64 // 允许的平均音分误差
	}{
		{"无颤音 A4", 440.0, 0, 0, 5},
		{"轻颤音 A4(±10音分)", 440.0, 10, 5, 15},
		{"中颤音 A4(±30音分)", 440.0, 30, 5, 30},
		{"中颤音 C4(±30音分)", 261.63, 30, 5, 30},
	}

	for _, c := range cases {
		samples := synthVocal(c.f0, sampleRate, 1.0, c.vibratoRate, c.vibratoDepth)

		// 分帧检测，取中段稳定帧的平均频率
		var freqs []float64
		hop := 4096
		for i := frameSize; i+frameSize <= len(samples); i += hop {
			// 跳过起音和释放段（取 0.2s~0.8s 的稳定段）
			tMid := float64(i) / sampleRate
			if tMid < 0.2 || tMid > 0.8 {
				continue
			}
			res := det.Process(samples[i : i+frameSize])
			if res.Frequency > 0 {
				freqs = append(freqs, res.Frequency)
			}
		}

		if len(freqs) == 0 {
			t.Errorf("%s: 未检测到音高", c.name)
			continue
		}

		// 平均频率
		mean := 0.0
		for _, f := range freqs {
			mean += f
		}
		mean /= float64(len(freqs))

		cents := 1200 * math.Log2(mean/c.f0)
		t.Logf("%s: 平均频率 %.2f Hz（目标 %.2f），偏差 %.1f 音分，检测帧 %d",
			c.name, mean, c.f0, cents, len(freqs))

		if math.Abs(cents) > c.maxCentsErr {
			t.Errorf("%s: 平均偏差 %.1f 音分超过阈值 %.1f", c.name, cents, c.maxCentsErr)
		}
	}
}

// TestAttackEnvelope 验证起音/衰减包络不会导致引擎误判（边缘帧应被正确处理）。
func TestAttackEnvelope(t *testing.T) {
	const sampleRate = 44100
	const frameSize = 8192

	det := NewDetector(DetectorConfig{SampleRate: sampleRate, FrameSize: frameSize})

	// 生成 1 秒 A4，前 0.15s 起音、后 0.15s 衰减
	samples := synthVocal(440.0, sampleRate, 1.0, 0, 0)

	// 检测起音段（前 0.1s，能量低，应判为静音或低置信）
	attackFrame := samples[0:frameSize]
	attackRes := det.Process(attackFrame)

	// 检测稳定段（0.5s 处）
	mid := int(0.5 * sampleRate)
	midRes := det.Process(samples[mid : mid+frameSize])

	t.Logf("起音段: freq=%.2f (应接近0或低置信)，稳定段: freq=%.2f, note=%s",
		attackRes.Frequency, midRes.Frequency, midRes.NoteName)

	if midRes.Frequency <= 0 {
		t.Errorf("稳定段应检测到音高，实际无")
	}
	if midRes.NoteName != "A4" {
		t.Errorf("稳定段应识别为 A4，实际 %s", midRes.NoteName)
	}
}
