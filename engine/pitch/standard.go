package pitch

import "math"

// 本文件实现七声自然音阶（do/re/mi/fa/so/la/si）标准音与音准判定逻辑。

// Solfege 唱名。
type Solfege string

// 七声唱名常量。
const (
	Do Solfege = "do"
	Re Solfege = "re"
	Mi Solfege = "mi"
	Fa Solfege = "fa"
	So Solfege = "so"
	La Solfege = "la"
	Si Solfege = "si"
)

// solfegeSteps 各唱名相对主音（do）的半音数，大调自然音阶。
var solfegeSteps = map[Solfege]int{
	Do: 0,
	Re: 2,
	Mi: 4,
	Fa: 5,
	So: 7,
	La: 9,
	Si: 11,
}

// solfegeNames 中文名，用于 UI 显示。
var solfegeNames = map[Solfege]string{
	Do: "哆", Re: "来", Mi: "咪", Fa: "发", So: "嗦", La: "啦", Si: "西",
}

// AllSolfege 返回按顺序排列的七声唱名。
func AllSolfege() []Solfege {
	return []Solfege{Do, Re, Mi, Fa, So, La, Si}
}

// SolfegeName 返回唱名的中文名。
func SolfegeName(s Solfege) string {
	if n, ok := solfegeNames[s]; ok {
		return n
	}
	return string(s)
}

// Key 调性，用主音（do）对应的半音索引表示（C=0, C#=1, ... B=11）。
type Key struct {
	RootNote int // 主音半音索引
}

// CKey C 大调。
var CKey = Key{RootNote: 0}

// StandardFrequency 返回某唱名在某八度下的标准频率（Hz）。
// 例如 StandardFrequency(Do, 4) = C4 = 261.63 Hz（C 大调）。
func (k Key) StandardFrequency(s Solfege, octave int) float64 {
	step, ok := solfegeSteps[s]
	if !ok {
		return 0
	}
	// 主音 do 在指定八度对应的半音绝对索引。
	noteIndex := k.RootNote + step
	for noteIndex >= 12 {
		noteIndex -= 12
		octave++
	}
	for noteIndex < 0 {
		noteIndex += 12
		octave--
	}
	return NoteToFrequency(noteIndex, octave)
}

// StandardNote 返回某唱名在某八度下的标准音名（半音索引与八度）。
func (k Key) StandardNote(s Solfege, octave int) (noteIndex, actualOctave int) {
	step, ok := solfegeSteps[s]
	if !ok {
		return -1, octave
	}
	noteIndex = k.RootNote + step
	actualOctave = octave
	for noteIndex >= 12 {
		noteIndex -= 12
		actualOctave++
	}
	for noteIndex < 0 {
		noteIndex += 12
		actualOctave--
	}
	return noteIndex, actualOctave
}

// Verdict 判定结果。
type Verdict int

// 判定等级。
const (
	VerdictPerfect Verdict = iota // 音准（|cents| ≤ 25）
	VerdictClose                  // 合格（25 < |cents| ≤ 50）
	VerdictSharp                  // 偏高（> 50）
	VerdictFlat                   // 偏低（< -50）
	VerdictOff                    // 未检测到音高
)

// String 返回判定等级的中文描述。
func (v Verdict) String() string {
	switch v {
	case VerdictPerfect:
		return "音准"
	case VerdictClose:
		return "合格"
	case VerdictSharp:
		return "偏高"
	case VerdictFlat:
		return "偏低"
	default:
		return "未检测到音高"
	}
}

// TuningResult 一次完整的音准判定结果。
type TuningResult struct {
	Solfege        Solfege  // 目标唱名
	TargetFreq     float64  // 标准频率（Hz）
	UserFreq       float64  // 用户实际频率（Hz），0 表示未检测到
	TargetNoteName string   // 标准音名，如 "C4"
	Cents          float64  // 音分偏差（正=偏高，负=偏低），已按八度等价折算
	Verdict        Verdict  // 判定等级
	Accurate       bool     // 是否音准（Perfect 或 Close）
	OctaveOffset   int      // 用户相对目标音的八度差（-1=低一个八度）
}

// FoldToOctave 将 userFreq 折到离 targetFreq 最近的同名八度。
//
// 音准训练的目标是「唱对音级」，而非「唱对绝对八度」：男声唱 do 通常落在 C3，
// 若目标设为 C4，严格比较会得到 -1200 音分、永远判「偏低」。折叠后仅比较音级内
// 偏差（|cents| ≤ 600），八度差由第二个返回值单独给出，供 UI 提示。
//
// 返回：(折叠后频率, 八度差)。八度差为负表示用户低于目标。
func FoldToOctave(userFreq, targetFreq float64) (float64, int) {
	if userFreq <= 0 || targetFreq <= 0 {
		return userFreq, 0
	}
	k := math.Round(math.Log2(targetFreq / userFreq))
	return userFreq * math.Pow(2, k), -int(k)
}

// Judge 判定用户实际频率相对某唱名标准音的偏差（八度等价语义）。
//
// userFreq 为 0 表示未检测到音高，返回 VerdictOff。
// 判定前先把 userFreq 折到离目标音最近的同名八度，因此「低八度/高八度模唱」
// 同样可判为音准；实际八度差记录在 TuningResult.OctaveOffset。
func (k Key) Judge(s Solfege, octave int, userFreq float64) TuningResult {
	targetFreq := k.StandardFrequency(s, octave)
	noteIndex, actualOctave := k.StandardNote(s, octave)

	res := TuningResult{
		Solfege:        s,
		TargetFreq:     targetFreq,
		UserFreq:       userFreq,
		TargetNoteName: FormatNoteName(noteIndex, actualOctave),
	}

	if userFreq <= 0 || targetFreq <= 0 {
		res.Verdict = VerdictOff
		return res
	}

	// 八度等价：折到最近的同名八度后再算音分
	folded, octaveOffset := FoldToOctave(userFreq, targetFreq)
	res.OctaveOffset = octaveOffset

	// cents = 1200 * log2(f_folded / f_target)
	cents := 1200.0 * math.Log2(folded/targetFreq)
	res.Cents = cents

	// epsilon 容差：避免浮点精度导致边界判定抖动（如恰好 25.0 音分被算成 25.0000001）。
	const eps = 0.001
	abs := math.Abs(cents)
	switch {
	case abs <= 25+eps:
		res.Verdict = VerdictPerfect
		res.Accurate = true
	case abs <= 50+eps:
		res.Verdict = VerdictClose
		res.Accurate = true
	case cents > 0:
		res.Verdict = VerdictSharp
	default:
		res.Verdict = VerdictFlat
	}
	return res
}
