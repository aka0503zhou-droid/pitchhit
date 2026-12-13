package bridge

import (
	"encoding/binary"
	"encoding/json"
	"math"
	"testing"
)

// 本文件是 bridge 层的「契约测试」。
//
// bridge 是 Go 引擎与 Kotlin 之间的唯一边界：Kotlin 侧按固定 JSON 字段名解析
// （frequency / noteName / cents / targetNoteName / verdict 等）。一旦字段名、
// 类型或语义发生变化，App 端会静默显示不出结果（历史上「有音名但没分数」即源于
// 数据流断裂）。因此这里逐字段锁死契约，防止回归。

// --- 测试辅助 ---

// f32LE 将 float32 切片编码为小端字节序列（与 Kotlin 侧 pcm16ToF32Bytes 对齐）。
func f32LE(samples []float32) []byte {
	out := make([]byte, len(samples)*4)
	for i, s := range samples {
		binary.LittleEndian.PutUint32(out[i*4:], math.Float32bits(s))
	}
	return out
}

// sine 生成指定频率、幅度、采样率的正弦波。
func sine(freq float64, sampleRate, n int, amp float64) []float32 {
	out := make([]float32, n)
	for i := 0; i < n; i++ {
		out[i] = float32(amp * math.Sin(2*math.Pi*freq*float64(i)/float64(sampleRate)))
	}
	return out
}

// decode 解析 JSON 为通用 map，便于按任意字段名断言。
func decode(t *testing.T, s string) map[string]interface{} {
	t.Helper()
	var m map[string]interface{}
	if err := json.Unmarshal([]byte(s), &m); err != nil {
		t.Fatalf("返回的不是合法 JSON: %v\n原始内容: %s", err, s)
	}
	return m
}

func num(t *testing.T, m map[string]interface{}, key string) float64 {
	t.Helper()
	v, ok := m[key]
	if !ok {
		t.Fatalf("缺少字段 %q，实际字段: %v", key, keys(m))
	}
	f, ok := v.(float64)
	if !ok {
		t.Fatalf("字段 %q 不是数字，实际类型 %T", key, v)
	}
	return f
}

func str(t *testing.T, m map[string]interface{}, key string) string {
	t.Helper()
	v, ok := m[key]
	if !ok {
		t.Fatalf("缺少字段 %q，实际字段: %v", key, keys(m))
	}
	s, ok := v.(string)
	if !ok {
		t.Fatalf("字段 %q 不是字符串，实际类型 %T", key, v)
	}
	return s
}

func keys(m map[string]interface{}) []string {
	out := make([]string, 0, len(m))
	for k := range m {
		out = append(out, k)
	}
	return out
}

// --- ProcessPCM 契约 ---

// TestProcessPCM_InvalidHandle 无效句柄必须返回 error 字段，而非空串或 panic。
func TestProcessPCM_InvalidHandle(t *testing.T) {
	out := ProcessPCM(999999, f32LE(make([]float32, DefaultFrameSize)))
	m := decode(t, out)
	if _, ok := m["error"]; !ok {
		t.Fatalf("无效句柄应返回 error 字段，实际: %s", out)
	}
}

// TestProcessPCM_440Hz 440Hz 正弦必须被识别为 A4，且 4 个字段齐全、类型正确。
func TestProcessPCM_440Hz(t *testing.T) {
	h := NewDetector(DefaultSampleRate, DefaultFrameSize)
	defer FreeDetector(h)

	pcm := f32LE(sine(440.0, DefaultSampleRate, DefaultFrameSize, 0.5))
	m := decode(t, ProcessPCM(h, pcm))

	freq := num(t, m, "frequency")
	if math.Abs(freq-440.0) > 1.0 {
		t.Fatalf("frequency 期望 ≈440，实际 %.3f", freq)
	}
	// 有音高时，以下字段必须存在（Kotlin 侧依赖它们显示音名/偏差）。
	if got := str(t, m, "noteName"); got != "A4" {
		t.Fatalf("noteName 期望 A4，实际 %q", got)
	}
	if got := int(num(t, m, "octave")); got != 4 {
		t.Fatalf("octave 期望 4，实际 %d", got)
	}
	if got := int(num(t, m, "noteIndex")); got != 9 {
		t.Fatalf("noteIndex 期望 9（A=9），实际 %d", got)
	}
	// A4 恰为标准音，cents 应接近 0。
	if c := num(t, m, "cents"); math.Abs(c) > 1.0 {
		t.Fatalf("cents 期望 ≈0，实际 %.3f", c)
	}
}

// TestProcessPCM_Silence 静音时 frequency 必须为 0，且不得输出 noteName，
// 否则 Kotlin 侧会把「未检测到」误显示为某个具体音名。
func TestProcessPCM_Silence(t *testing.T) {
	h := NewDetector(DefaultSampleRate, DefaultFrameSize)
	defer FreeDetector(h)

	m := decode(t, ProcessPCM(h, f32LE(make([]float32, DefaultFrameSize))))
	if freq := num(t, m, "frequency"); freq != 0 {
		t.Fatalf("静音时 frequency 期望 0，实际 %.3f", freq)
	}
	if _, ok := m["noteName"]; ok {
		t.Fatalf("静音时不应输出 noteName，实际: %v", keys(m))
	}
}

// TestProcessPCM_AllSolfege 七声音阶（C4 调）逐个必须识别为正确音名。
func TestProcessPCM_AllSolfege(t *testing.T) {
	h := NewDetector(DefaultSampleRate, DefaultFrameSize)
	defer FreeDetector(h)

	cases := []struct {
		freq float64
		name string
	}{
		{261.63, "C4"}, // do
		{293.66, "D4"}, // re
		{329.63, "E4"}, // mi
		{349.23, "F4"}, // fa
		{392.00, "G4"}, // so
		{440.00, "A4"}, // la
		{493.88, "B4"}, // si
	}
	for _, c := range cases {
		pcm := f32LE(sine(c.freq, DefaultSampleRate, DefaultFrameSize, 0.5))
		m := decode(t, ProcessPCM(h, pcm))
		if got := str(t, m, "noteName"); got != c.name {
			t.Errorf("%.2fHz 期望 %s，实际 %s", c.freq, c.name, got)
		}
	}
}

// --- JudgeTuning 契约 ---

// TestJudgeTuning_Contract 返回必须包含 Kotlin 侧解析的全部 7 个字段。
func TestJudgeTuning_Contract(t *testing.T) {
	m := decode(t, JudgeTuning(0, "la", 4, 440.0))

	required := []string{
		"solfege", "targetFreq", "userFreq",
		"targetNoteName", "cents", "verdict", "accurate",
	}
	for _, k := range required {
		if _, ok := m[k]; !ok {
			t.Fatalf("JudgeTuning 缺少契约字段 %q，实际字段: %v", k, keys(m))
		}
	}
	if got := str(t, m, "solfege"); got != "la" {
		t.Fatalf("solfege 期望 la，实际 %q", got)
	}
	if got := str(t, m, "targetNoteName"); got != "A4" {
		t.Fatalf("targetNoteName 期望 A4，实际 %q", got)
	}
	if got := num(t, m, "targetFreq"); math.Abs(got-440.0) > 0.01 {
		t.Fatalf("targetFreq 期望 440，实际 %.3f", got)
	}
	// accurate 必须是布尔，Kotlin 用 optBoolean 读取。
	if _, ok := m["accurate"].(bool); !ok {
		t.Fatalf("accurate 期望布尔，实际类型 %T", m["accurate"])
	}
}

// TestJudgeTuning_CentsSign 音分符号必须正确：偏高为正、偏低为负。
func TestJudgeTuning_CentsSign(t *testing.T) {
	// 目标 A4=440。偏高 20 音分。
	sharp := 440.0 * math.Pow(2, 20.0/1200.0)
	m1 := decode(t, JudgeTuning(0, "la", 4, sharp))
	if c := num(t, m1, "cents"); c <= 0 || math.Abs(c-20) > 0.5 {
		t.Fatalf("偏高 20 音分时 cents 期望 ≈+20，实际 %.3f", c)
	}
	if v := str(t, m1, "verdict"); v != "音准" {
		t.Fatalf("偏高 20 音分应在音准区内，实际判定 %q", v)
	}

	// 偏低 20 音分。
	flat := 440.0 * math.Pow(2, -20.0/1200.0)
	m2 := decode(t, JudgeTuning(0, "la", 4, flat))
	if c := num(t, m2, "cents"); c >= 0 || math.Abs(c+20) > 0.5 {
		t.Fatalf("偏低 20 音分时 cents 期望 ≈-20，实际 %.3f", c)
	}
}

// TestJudgeTuning_Boundaries 判定阈值边界：25 音分仍属音准，50 音分仍属合格，超出即偏高/偏低。
func TestJudgeTuning_Boundaries(t *testing.T) {
	base := 440.0
	cases := []struct {
		cents    float64
		verdict  string
		accurate bool
	}{
		{0, "音准", true},
		{25, "音准", true},   // 边界：恰好 25 仍算音准（eps 容差）
		{-25, "音准", true},
		{30, "合格", true},
		{50, "合格", true}, // 边界：恰好 50 仍算合格
		{-50, "合格", true},
		{60, "偏高", false},
		{-60, "偏低", false},
	}
	for _, c := range cases {
		freq := base * math.Pow(2, c.cents/1200.0)
		m := decode(t, JudgeTuning(0, "la", 4, freq))
		if got := str(t, m, "verdict"); got != c.verdict {
			t.Errorf("%+.0f 音分判定期望 %q，实际 %q", c.cents, c.verdict, got)
		}
		if got := m["accurate"].(bool); got != c.accurate {
			t.Errorf("%+.0f 音分 accurate 期望 %v，实际 %v", c.cents, c.accurate, got)
		}
	}
}

// TestJudgeTuning_ZeroFreq 未检测到音高（userFreq=0）时必须返回「未检测到音高」且 non-accurate。
func TestJudgeTuning_ZeroFreq(t *testing.T) {
	m := decode(t, JudgeTuning(0, "do", 4, 0))
	if v := str(t, m, "verdict"); v != "未检测到音高" {
		t.Fatalf("userFreq=0 期望「未检测到音高」，实际 %q", v)
	}
	if m["accurate"].(bool) {
		t.Fatal("userFreq=0 时 accurate 必须为 false")
	}
}

// --- StandardFrequency 契约 ---

// TestStandardFrequency 七声标准音基准值（C 大调，第 4 八度）。
func TestStandardFrequency(t *testing.T) {
	cases := []struct {
		solfege string
		want    float64
	}{
		{"do", 261.63},
		{"re", 293.66},
		{"mi", 329.63},
		{"fa", 349.23},
		{"so", 392.00},
		{"la", 440.00},
		{"si", 493.88},
	}
	for _, c := range cases {
		got := StandardFrequency(0, c.solfege, 4)
		if math.Abs(got-c.want) > 0.1 {
			t.Errorf("%s 期望 %.2fHz，实际 %.2fHz", c.solfege, c.want, got)
		}
	}
}

// TestStandardFrequency_KeyShift 移动 do：G 调（keyRoot=7）的 do 应为 G4=392Hz。
func TestStandardFrequency_KeyShift(t *testing.T) {
	if got := StandardFrequency(7, "do", 4); math.Abs(got-392.0) > 0.5 {
		t.Fatalf("G 调 do 期望 ≈392Hz，实际 %.2fHz", got)
	}
	// G 调 do 与 C 调 so 同频。
	if a, b := StandardFrequency(7, "do", 4), StandardFrequency(0, "so", 4); math.Abs(a-b) > 0.01 {
		t.Fatalf("G 调 do 应等于 C 调 so：%.3f vs %.3f", a, b)
	}
}

// --- 句柄生命周期 ---

// TestFreeDetector 释放后句柄失效，再次调用应返回 error。
func TestFreeDetector(t *testing.T) {
	h := NewDetector(DefaultSampleRate, DefaultFrameSize)
	if h == 0 {
		t.Fatal("NewDetector 不应返回 0 句柄")
	}
	// 释放前可用。
	m := decode(t, ProcessPCM(h, f32LE(sine(440, DefaultSampleRate, DefaultFrameSize, 0.5))))
	if _, ok := m["frequency"]; !ok {
		t.Fatalf("释放前应能正常识别，实际: %v", keys(m))
	}

	FreeDetector(h)

	after := decode(t, ProcessPCM(h, f32LE(make([]float32, DefaultFrameSize))))
	if _, ok := after["error"]; !ok {
		t.Fatalf("释放后应返回 error，实际: %v", keys(after))
	}
}

// TestMultipleDetectors 多句柄互不干扰（模拟 App 端重建检测器场景）。
func TestMultipleDetectors(t *testing.T) {
	h1 := NewDetector(DefaultSampleRate, DefaultFrameSize)
	h2 := NewDetector(DefaultSampleRate, DefaultFrameSize)
	defer FreeDetector(h1)
	defer FreeDetector(h2)

	if h1 == h2 {
		t.Fatal("两次 NewDetector 应返回不同句柄")
	}
	for _, h := range []int{h1, h2} {
		m := decode(t, ProcessPCM(h, f32LE(sine(440, DefaultSampleRate, DefaultFrameSize, 0.5))))
		if got := str(t, m, "noteName"); got != "A4" {
			t.Fatalf("句柄 %d 期望 A4，实际 %q", h, got)
		}
	}
}
