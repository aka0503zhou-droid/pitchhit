package pitch

import (
	"math"
	"testing"
)

// 本文件测试边界条件与异常输入，确保引擎在各种边缘情况下不崩溃、行为正确。

// TestEdgeCases 验证各种异常输入的鲁棒性。
func TestEdgeCases(t *testing.T) {
	const sampleRate = 44100
	const frameSize = 8192
	det := NewDetector(DetectorConfig{SampleRate: sampleRate, FrameSize: frameSize})

	t.Run("空帧", func(t *testing.T) {
		res := det.Process(nil)
		if res.Frequency != 0 {
			t.Errorf("空帧应返回 0，实际 %v", res.Frequency)
		}
	})

	t.Run("短帧（不足 FrameSize）", func(t *testing.T) {
		res := det.Process(make([]float32, 100))
		if res.Frequency != 0 {
			t.Errorf("短帧应返回 0（或安全处理），实际 %v", res.Frequency)
		}
	})

	t.Run("直流偏移", func(t *testing.T) {
		// 全 0.5 的直流信号（无交流成分）应判为无音高或稳定处理
		frame := make([]float32, frameSize)
		for i := range frame {
			frame[i] = 0.5
		}
		res := det.Process(frame)
		// 直流信号没有周期，应返回 0 或极低置信
		if res.Frequency > 0 {
			t.Logf("直流偏移返回 freq=%v（可接受，但应无意义）", res.Frequency)
		}
	})

	t.Run("削波信号", func(t *testing.T) {
		// 满幅正弦波削波（±1.0 超出）
		frame := make([]float32, frameSize)
		for i := range frame {
			v := 1.5 * math.Sin(2*math.Pi*440*float64(i)/sampleRate)
			if v > 1.0 {
				v = 1.0
			} else if v < -1.0 {
				v = -1.0
			}
			frame[i] = float32(v)
		}
		res := det.Process(frame)
		if res.Frequency <= 0 {
			t.Errorf("削波正弦波应检测到 440Hz，实际 %v", res.Frequency)
		}
		if res.NoteName != "A4" {
			t.Errorf("削波信号应识别 A4，实际 %s", res.NoteName)
		}
	})

	t.Run("极低频率", func(t *testing.T) {
		// 40Hz（低于 minFreq=60）
		frame := synthSine(40.0, sampleRate, frameSize, 0)
		res := det.Process(frame)
		if res.Frequency > 0 {
			t.Logf("40Hz 返回 %v（低于检测下限，可能为 0）", res.Frequency)
		}
	})

	t.Run("极高频率", func(t *testing.T) {
		// 2000Hz（高于 maxFreq=1500）
		frame := synthSine(2000.0, sampleRate, frameSize, 0)
		res := det.Process(frame)
		if res.Frequency > 0 {
			t.Logf("2000Hz 返回 %v（高于检测上限，可能为 0）", res.Frequency)
		}
	})
}

// TestLowVolumeThreshold 验证静音门限（energyGate）能正确区分静音与低音量人声。
func TestLowVolumeThreshold(t *testing.T) {
	const sampleRate = 44100
	const frameSize = 8192

	// 用较高 energyGate 的检测器，验证低音量信号被过滤
	det := NewDetector(DetectorConfig{
		SampleRate: sampleRate,
		FrameSize:  frameSize,
		EnergyGate: 0.05, // 较高门限
	})

	t.Run("静音", func(t *testing.T) {
		res := det.Process(make([]float32, frameSize))
		if res.Frequency != 0 {
			t.Errorf("静音应返回 0")
		}
	})

	t.Run("低音量正弦波", func(t *testing.T) {
		// 幅度 0.01 的 440Hz（RMS≈0.007 < 0.05 门限）
		frame := make([]float32, frameSize)
		for i := range frame {
			frame[i] = 0.01 * float32(math.Sin(2*math.Pi*440*float64(i)/sampleRate))
		}
		res := det.Process(frame)
		if res.Frequency != 0 {
			t.Errorf("低音量（低于门限）应判为静音，实际 %v", res.Frequency)
		}
	})

	t.Run("正常音量正弦波", func(t *testing.T) {
		// 幅度 0.5 的 440Hz（RMS≈0.35 > 0.05 门限）
		frame := synthSine(440.0, sampleRate, frameSize, 0)
		res := det.Process(frame)
		if res.Frequency <= 0 {
			t.Errorf("正常音量应检测到音高")
		}
	})
}

// TestJudgeBoundaries 验证判定阈值的精确边界（25/50 音分）。
func TestJudgeBoundaries(t *testing.T) {
	// 精确构造 25、50 音分偏差
	la := CKey.StandardFrequency(La, 4) // 440

	cases := []struct {
		name     string
		freq     float64
		expected Verdict
	}{
		{"恰好25音分", la * math.Pow(2, 25.0/1200), VerdictPerfect},  // |cents|=25 边界应属音准
		{"略超25音分", la * math.Pow(2, 25.1/1200), VerdictClose},    // 25.1 应属合格
		{"恰好50音分", la * math.Pow(2, 50.0/1200), VerdictClose},    // |cents|=50 边界应属合格
		{"略超50音分", la * math.Pow(2, 50.1/1200), VerdictSharp},    // 50.1 应属偏高
		{"负50音分", la * math.Pow(2, -50.0/1200), VerdictClose},     // -50 边界
		{"负50.1音分", la * math.Pow(2, -50.1/1200), VerdictFlat},    // -50.1 偏低
	}

	for _, c := range cases {
		res := CKey.Judge(La, 4, c.freq)
		if res.Verdict != c.expected {
			t.Errorf("%s: verdict=%v, want %v（cents=%.2f）", c.name, res.Verdict, c.expected, res.Cents)
		}
	}
}

// TestConcurrency 验证检测器可被并发调用（Process 方法应线程安全）。
func TestConcurrency(t *testing.T) {
	const sampleRate = 44100
	const frameSize = 8192
	det := NewDetector(DetectorConfig{SampleRate: sampleRate, FrameSize: frameSize})

	done := make(chan bool, 16)
	for g := 0; g < 16; g++ {
		go func(id int) {
			defer func() { done <- true }()
			frame := synthSine(440.0, sampleRate, frameSize, float64(id)*0.1)
			for i := 0; i < 50; i++ {
				res := det.Process(frame)
				if res.Frequency > 0 && res.NoteName != "A4" {
					t.Errorf("并发调用结果异常: %s", res.NoteName)
					return
				}
			}
		}(g)
	}
	for g := 0; g < 16; g++ {
		<-done
	}
}
