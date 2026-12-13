package pitch

import "math"

// yin 实现基于 de Cheveigné & Kawahara (2002) 的 YIN 基频提取算法。
// 输入为单声道 float32 PCM（取值 [-1, 1]）。

const (
	// defaultYinThreshold YIN 累积均值归一化差函数的判定阈值，越低越严格。
	defaultYinThreshold = 0.1
	// minFreq 可检测的最低基频（Hz），对应最大周期。
	minFreq = 60.0
	// maxFreq 可检测的最高基频（Hz），对应最小周期。
	maxFreq = 1500.0
)

// yinPitch 对单帧样本执行 YIN 算法，返回基频（Hz）。
// 若无法可靠检测，返回 0。
func yinPitch(frame []float32, sampleRate int, threshold float64) float64 {
	n := len(frame)
	if n == 0 || sampleRate <= 0 {
		return 0
	}
	if threshold <= 0 {
		threshold = defaultYinThreshold
	}

	// 周期搜索范围：tauMin..tauMax（由 min/max 频率限定）。
	tauMax := int(float64(sampleRate) / minFreq)
	tauMin := int(float64(sampleRate) / maxFreq)
	if tauMax > n/2 {
		tauMax = n / 2
	}
	if tauMin < 2 {
		tauMin = 2
	}
	if tauMax <= tauMin {
		return 0
	}

	// 差函数 d(tau) = Σ (x[i] - x[i+tau])^2
	d := make([]float64, tauMax+1)
	for tau := 0; tau <= tauMax; tau++ {
		var sum float64
		for i := 0; i < n-tau; i++ {
			diff := float64(frame[i]) - float64(frame[i+tau])
			sum += diff * diff
		}
		d[tau] = sum
	}

	// 累积均值归一化差函数 d'(tau)。
	// d'(0) 定义为 1；d'(tau) = d(tau) * tau / Σ_{j=1..tau} d(j)。
	dPrime := make([]float64, tauMax+1)
	dPrime[0] = 1.0
	var runningSum float64
	for tau := 1; tau <= tauMax; tau++ {
		runningSum += d[tau]
		if runningSum == 0 {
			dPrime[tau] = 1.0
		} else {
			dPrime[tau] = d[tau] * float64(tau) / runningSum
		}
	}

	// 寻找第一个低于阈值且为局部最小的 tau。
	tauEstimate := -1
	for tau := tauMin; tau <= tauMax; tau++ {
		if dPrime[tau] < threshold {
			// 向后找局部最小点
			for tau+1 <= tauMax && dPrime[tau+1] < dPrime[tau] {
				tau++
			}
			tauEstimate = tau
			break
		}
	}
	if tauEstimate == -1 {
		return 0
	}

	// 抛物线插值细化周期（亚采样精度）。
	tauRefined := parabolicInterpolation(dPrime, tauEstimate)
	if tauRefined <= 0 {
		tauRefined = float64(tauEstimate)
	}

	freq := float64(sampleRate) / tauRefined
	if freq < minFreq || freq > maxFreq {
		return 0
	}
	return freq
}

// parabolicInterpolation 在离散序列 x 的峰值附近做抛物线插值，
// 返回更精确的峰值位置（浮点索引）。
func parabolicInterpolation(x []float64, idx int) float64 {
	if idx <= 0 || idx >= len(x)-1 {
		return float64(idx)
	}
	a := x[idx-1]
	b := x[idx]
	c := x[idx+1]
	denom := a - 2*b + c
	if denom == 0 {
		return float64(idx)
	}
	// 极小值点偏移 delta = 0.5 * (a - c) / (a - 2b + c)
	delta := 0.5 * (a - c) / denom
	// 限制偏移在 [-1, 1] 内，避免异常外推。
	if delta > 1 {
		delta = 1
	} else if delta < -1 {
		delta = -1
	}
	return float64(idx) + delta
}

// autocorrPitch 归一化自相关基频估计，作为 YIN 的备选/交叉验证。
// 主要用于检测与消除倍频（八度）错误。返回基频（Hz），失败返回 0。
func autocorrPitch(frame []float32, sampleRate int) float64 {
	n := len(frame)
	if n == 0 || sampleRate <= 0 {
		return 0
	}
	tauMax := int(float64(sampleRate) / minFreq)
	if tauMax > n/2 {
		tauMax = n / 2
	}
	tauMin := int(float64(sampleRate) / maxFreq)
	if tauMin < 1 {
		tauMin = 1
	}

	// 零均值化并计算能量，避免直流偏移影响。
	mean := 0.0
	for _, v := range frame {
		mean += float64(v)
	}
	mean /= float64(n)

	x := make([]float64, n)
	var energy float64
	for i, v := range frame {
		x[i] = float64(v) - mean
		energy += x[i] * x[i]
	}
	if energy == 0 {
		return 0
	}

	bestTau := -1
	bestVal := -1.0
	for tau := tauMin; tau <= tauMax; tau++ {
		var sum float64
		for i := 0; i < n-tau; i++ {
			sum += x[i] * x[i+tau]
		}
		// 归一化自相关：r(tau) = sum / energy（近似，忽略边界能量差异）
		r := sum / energy
		if r > bestVal {
			bestVal = r
			bestTau = tau
		}
	}
	if bestTau <= 0 || bestVal < 0.3 {
		return 0
	}
	freq := float64(sampleRate) / float64(bestTau)
	if freq < minFreq || freq > maxFreq {
		return 0
	}
	return freq
}

// rms 计算帧的均方根能量，用于静音检测。
func rms(frame []float32) float64 {
	if len(frame) == 0 {
		return 0
	}
	var sum float64
	for _, v := range frame {
		sum += float64(v) * float64(v)
	}
	return math.Sqrt(sum / float64(len(frame)))
}
