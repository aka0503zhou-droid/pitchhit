package pitch

import (
	"math"
	"testing"
)

// synthSine 生成指定频率的正弦波样本（float32，[-1,1]）。
func synthSine(freq float64, sampleRate, n int, phase float64) []float32 {
	out := make([]float32, n)
	for i := 0; i < n; i++ {
		t := float64(i) / float64(sampleRate)
		out[i] = float32(math.Sin(2*math.Pi*freq*t + phase))
	}
	return out
}

// synthNoise 生成白噪声样本。
func synthNoise(n int, seed uint64) []float32 {
	out := make([]float32, n)
	state := seed
	for i := 0; i < n; i++ {
		// 线性同余伪随机，[-1,1]
		state = state*6364136223846793005 + 1442695040888963407
		out[i] = float32(float64(int64(state>>33))/float64(1<<30) - 1.0)
	}
	return out
}

func TestFrequencyToNote(t *testing.T) {
	cases := []struct {
		freq      float64
		noteIndex int
		octave    int
		name      string
	}{
		{440.0, 9, 4, "A4"},   // A4
		{261.63, 0, 4, "C4"},  // C4
		{293.66, 2, 4, "D4"},  // D4
		{329.63, 4, 4, "E4"},  // E4
		{349.23, 5, 4, "F4"},  // F4
		{392.00, 7, 4, "G4"},  // G4
		{493.88, 11, 4, "B4"}, // B4
		{220.0, 9, 3, "A3"},   // A3
	}
	for _, c := range cases {
		noteIndex, octave, cents := FrequencyToNote(c.freq)
		name := FormatNoteName(noteIndex, octave)
		if noteIndex != c.noteIndex || octave != c.octave {
			t.Errorf("FrequencyToNote(%v) = (%d,%d,%v), want (%d,%d)", c.freq, noteIndex, octave, cents, c.noteIndex, c.octave)
		}
		if name != c.name {
			t.Errorf("FormatNoteName(%v) = %q, want %q", c.freq, name, c.name)
		}
		if math.Abs(cents) > 1 {
			t.Errorf("FrequencyToNote(%v) cents=%v, 期望接近 0", c.freq, cents)
		}
	}
}

func TestNoteToFrequencyRoundTrip(t *testing.T) {
	for noteIndex := 0; noteIndex < 12; noteIndex++ {
		for octave := 3; octave <= 5; octave++ {
			f := NoteToFrequency(noteIndex, octave)
			gotIndex, gotOctave, cents := FrequencyToNote(f)
			if gotIndex != noteIndex || gotOctave != octave {
				t.Errorf("roundtrip(%d,%d)=%v -> (%d,%d,%v)", noteIndex, octave, f, gotIndex, gotOctave, cents)
			}
			if math.Abs(cents) > 1e-6 {
				t.Errorf("roundtrip cents 不为 0: %v", cents)
			}
		}
	}
}

func TestYINPitchAccuracy(t *testing.T) {
	const sampleRate = 44100
	const frameSize = 1024
	// 测试各标准音频率，YIN 应识别到误差 < 1 cent。
	testFreqs := []float64{261.63, 293.66, 329.63, 349.23, 392.00, 440.00, 493.88}
	for _, f := range testFreqs {
		frame := synthSine(f, sampleRate, frameSize, 0)
		got := yinPitch(frame, sampleRate, defaultYinThreshold)
		if got <= 0 {
			t.Errorf("YIN(%v Hz) 未检测到音高", f)
			continue
		}
		cents := 1200 * math.Log2(got/f)
		if math.Abs(cents) > 1.0 {
			t.Errorf("YIN(%v Hz) = %v Hz (%.2f cents)，误差超过 1 cent", f, got, cents)
		}
	}
}

func TestYINSilence(t *testing.T) {
	const sampleRate = 44100
	const frameSize = 1024
	silence := make([]float32, frameSize) // 全零 = 静音
	got := yinPitch(silence, sampleRate, defaultYinThreshold)
	if got != 0 {
		t.Errorf("静音应返回 0，实际 %v", got)
	}
}

func TestDetectorProcess(t *testing.T) {
	const sampleRate = 44100
	const frameSize = 8192
	d := NewDetector(DetectorConfig{SampleRate: sampleRate, FrameSize: frameSize})

	// A4 标准音应识别为 A4，音分偏差接近 0。
	frame := synthSine(440.0, sampleRate, frameSize, 0)
	res := d.Process(frame)
	if res.Frequency <= 0 {
		t.Fatalf("440Hz 未检测到音高")
	}
	if res.NoteName != "A4" {
		t.Errorf("440Hz 识别为 %s，期望 A4", res.NoteName)
	}
	if math.Abs(res.Cents) > 5 {
		t.Errorf("440Hz cents=%v，期望接近 0", res.Cents)
	}

	// 静音应返回无音高。
	res = d.Process(make([]float32, frameSize))
	if res.Frequency != 0 {
		t.Errorf("静音应无音高，实际 %v Hz", res.Frequency)
	}
}

func TestKeyStandardFrequency(t *testing.T) {
	// C 大调：do=C4, re=D4, mi=E4, fa=F4, so=G4, la=A4, si=B4
	expected := map[Solfege]float64{
		Do: 261.63, Re: 293.66, Mi: 329.63, Fa: 349.23, So: 392.00, La: 440.00, Si: 493.88,
	}
	for _, s := range AllSolfege() {
		got := CKey.StandardFrequency(s, 4)
		want := expected[s]
		if math.Abs(got-want) > 0.05 {
			t.Errorf("StandardFrequency(%s,4)=%v, want %v", s, got, want)
		}
	}
}

func TestJudge(t *testing.T) {
	cases := []struct {
		name     string
		userFreq float64
		verdict  Verdict
		accurate bool
	}{
		{"完全准确", 440.0, VerdictPerfect, true},
		{"偏高20音分", 440 * math.Pow(2, 20.0/1200), VerdictPerfect, true},
		{"偏低20音分", 440 * math.Pow(2, -20.0/1200), VerdictPerfect, true},
		{"偏高40音分", 440 * math.Pow(2, 40.0/1200), VerdictClose, true},
		{"偏高60音分", 440 * math.Pow(2, 60.0/1200), VerdictSharp, false},
		{"偏低60音分", 440 * math.Pow(2, -60.0/1200), VerdictFlat, false},
		{"无音高", 0, VerdictOff, false},
	}
	for _, c := range cases {
		res := CKey.Judge(La, 4, c.userFreq)
		if res.Verdict != c.verdict {
			t.Errorf("%s: verdict=%v, want %v", c.name, res.Verdict, c.verdict)
		}
		if res.Accurate != c.accurate {
			t.Errorf("%s: accurate=%v, want %v", c.name, res.Accurate, c.accurate)
		}
		if c.userFreq > 0 && math.Abs(res.TargetFreq-440.0) > 0.05 {
			t.Errorf("%s: target=%v, want 440", c.name, res.TargetFreq)
		}
	}
}

func TestDetectorOctaveError(t *testing.T) {
	// 用含谐波的信号（基频 + 二次谐波）验证倍频错误被抑制。
	const sampleRate = 44100
	const frameSize = 8192
	d := NewDetector(DetectorConfig{SampleRate: sampleRate, FrameSize: frameSize})
	f0 := 261.63 // C4
	frame := make([]float32, frameSize)
	for i := 0; i < frameSize; i++ {
		t := float64(i) / sampleRate
		// 基频 1.0 + 二次谐波 0.5（谐波丰富，易触发倍频误判）
		v := math.Sin(2*math.Pi*f0*t) + 0.5*math.Sin(2*math.Pi*2*f0*t)
		frame[i] = float32(v)
	}
	res := d.Process(frame)
	if res.Frequency <= 0 {
		t.Fatalf("含谐波信号未检测到音高")
	}
	// 识别出的基频不应是 f0 的 2 倍（倍频错误）。
	if res.Frequency > f0*1.8 {
		t.Errorf("出现倍频错误：f0=%v, 识别=%v", f0, res.Frequency)
	}
	cents := 1200 * math.Log2(res.Frequency/f0)
	if math.Abs(cents) > 20 {
		t.Errorf("含谐波信号识别偏差过大：%.2f cents", cents)
	}
}

// TestFoldToOctave 八度折叠的边界行为。
func TestFoldToOctave(t *testing.T) {
	cases := []struct {
		name       string
		user, tgt  float64
		wantOffset int
		wantFolded float64
	}{
		{"同八度不改动", 261.6256, 261.6256, 0, 261.6256},
		{"低一个八度折上来", 130.8128, 261.6256, -1, 261.6256},
		{"高一个八度折下去", 523.2511, 261.6256, 1, 261.6256},
		{"低两个八度", 65.4064, 261.6256, -2, 261.6256},
		{"非法用户频率原样返回", 0, 261.6256, 0, 0},
		{"非法目标频率原样返回", 261.6256, 0, 0, 261.6256},
	}
	for _, c := range cases {
		folded, off := FoldToOctave(c.user, c.tgt)
		if off != c.wantOffset {
			t.Errorf("%s: octaveOffset=%d, want %d", c.name, off, c.wantOffset)
		}
		if math.Abs(folded-c.wantFolded) > 0.01 {
			t.Errorf("%s: folded=%.4f, want %.4f", c.name, folded, c.wantFolded)
		}
	}
}

// TestJudgeOctaveEquivalent 八度等价判定：模唱低/高八度必须判准，唱错音级必须判错。
//
// 这是「男声唱 do 永远偏低」缺陷的 Go 侧回归测试。
func TestJudgeOctaveEquivalent(t *testing.T) {
	cases := []struct {
		name         string
		solfege      Solfege
		octave       int
		userFreq     float64
		wantVerdict  Verdict
		wantAccurate bool
		wantOffset   int
	}{
		{"低八度唱 do（C3 对 C4）", Do, 4, 130.8128, VerdictPerfect, true, -1},
		{"高八度唱 do（C5 对 C4）", Do, 4, 523.2511, VerdictPerfect, true, 1},
		{"低两个八度唱 do（C2 对 C4）", Do, 4, 65.4064, VerdictPerfect, true, -2},
		{"同八度唱 do", Do, 4, 261.6256, VerdictPerfect, true, 0},
		{"la 低八度（A3 对 A4）", La, 4, 220.0, VerdictPerfect, true, -1},
		{"唱错音级（G3 对 C4）", Do, 4, 196.0, VerdictFlat, false, 0},
		{"未检测到音高", Do, 4, 0, VerdictOff, false, 0},
	}
	for _, c := range cases {
		res := CKey.Judge(c.solfege, c.octave, c.userFreq)
		if res.Verdict != c.wantVerdict {
			t.Errorf("%s: verdict=%v, want %v (cents=%.1f)", c.name, res.Verdict, c.wantVerdict, res.Cents)
		}
		if res.Accurate != c.wantAccurate {
			t.Errorf("%s: accurate=%v, want %v", c.name, res.Accurate, c.wantAccurate)
		}
		if res.OctaveOffset != c.wantOffset {
			t.Errorf("%s: octaveOffset=%d, want %d", c.name, res.OctaveOffset, c.wantOffset)
		}
		// 八度等价后，音分必须落在 ±600 内
		if c.userFreq > 0 && math.Abs(res.Cents) > 600 {
			t.Errorf("%s: |cents|=%.1f 超出八度折叠范围", c.name, math.Abs(res.Cents))
		}
	}
}
