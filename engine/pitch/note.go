// Package pitch 提供音高识别（基频提取）、音名映射与七声标准音判定能力。
//
// 核心设计：
//   - 算法层（本包）不依赖任何设备/平台，可纯命令行 + 单元测试验证；
//   - 桥接层（bridge.go）通过 gomobile 暴露给安卓，仅用基础类型；
//   - 标准音采用十二平均律，A4 = 440.0 Hz。
package pitch

import "math"

// Result 单帧音高识别结果。
type Result struct {
	// Frequency 基频（Hz）。为 0 表示未检测到稳定音高（静音或噪声）。
	Frequency float64
	// NoteIndex 半音索引，C=0, C#=1, ..., B=11。Frequency 为 0 时无意义。
	NoteIndex int
	// Octave 八度编号（科学音高记号，A4=440Hz）。
	Octave int
	// Cents 相对最近半音的音分偏差，[-50, +50)。
	Cents float64
	// NoteName 音名 + 八度，如 "C4"、"A4"。Frequency 为 0 时为空字符串。
	NoteName string
}

// NoteNames 半音索引到音名的映射，C=0 ... B=11。
var NoteNames = [12]string{"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"}

// ReferenceA4 标准音 A4 的频率（Hz）。
const ReferenceA4 = 440.0

// FrequencyToNote 将频率转换为最接近的半音索引、八度与音分偏差。
// 返回 noteIndex（0..11）、octave 与 cents（[-50, +50)）。
func FrequencyToNote(freq float64) (noteIndex, octave int, cents float64) {
	// midi = 69 + 12 * log2(f / 440)
	midi := 69.0 + 12.0*math.Log2(freq/ReferenceA4)
	rounded := math.Round(midi)
	noteIndex = int(math.Mod(rounded, 12.0))
	if noteIndex < 0 {
		noteIndex += 12
	}
	// 科学音高记号：midi 0 = C-1，故 octave = floor(midi/12) - 1。
	// 例：A4 midi=69 → floor(69/12)-1 = 5-1 = 4。
	octave = int(math.Floor(rounded/12.0)) - 1
	cents = (midi - rounded) * 100.0
	return
}

// NoteToFrequency 将半音索引与八度转换为标准频率（Hz）。
// 采用科学音高记号：C4 对应 midi 60。
func NoteToFrequency(noteIndex, octave int) float64 {
	midi := float64((octave+1)*12 + noteIndex)
	return ReferenceA4 * math.Pow(2.0, (midi-69.0)/12.0)
}

// Midinote 返回半音索引 + 八度对应的 MIDI 编号（C4 = 60）。
func Midinote(noteIndex, octave int) int {
	return (octave+1)*12 + noteIndex
}

// FormatNoteName 返回音名 + 八度字符串，如 "C4"。
func FormatNoteName(noteIndex, octave int) string {
	if noteIndex < 0 || noteIndex > 11 {
		return ""
	}
	return NoteNames[noteIndex] + itoa(octave)
}

func itoa(n int) string {
	if n == 0 {
		return "0"
	}
	neg := n < 0
	if neg {
		n = -n
	}
	var buf [16]byte
	i := len(buf)
	for n > 0 {
		i--
		buf[i] = byte('0' + n%10)
		n /= 10
	}
	if neg {
		i--
		buf[i] = '-'
	}
	return string(buf[i:])
}
