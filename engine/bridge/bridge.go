// Package bridge 提供 gomobile 的 JNI 导出接口，供安卓端调用。
//
// gomobile 的 JNI 边界只支持基础类型（int、float、double、string、[]byte 等），
// 不支持 []float32 切片、struct、error、map 等。因此本桥接层遵循以下约定：
//   - PCM 音频用 []byte 传递（float32 小端序列化）；
//   - 复杂结果用 JSON 字符串返回；
//   - 检测器实例用 int 句柄管理（gomobile 不支持返回指针/对象）。
package bridge

import (
	"encoding/binary"
	"encoding/json"
	"math"
	"sync"

	"trainer/engine/pitch"
)

// detector 句柄管理：gomobile 无法跨 JNI 边界返回 Go 指针，
// 因此用全局注册表 + 递增句柄来管理检测器实例。
var (
	mu        sync.Mutex
	nextID    int
	detectors = map[int]*pitch.PitchDetector{}
)

// DefaultSampleRate 默认采样率。
const DefaultSampleRate = 44100

// DefaultFrameSize 默认帧长（go-yinfft 要求 2 的幂）。
const DefaultFrameSize = 8192

// NewDetector 创建一个音高检测器，返回句柄。
// sampleRate：采样率（Hz），建议 44100；frameSize：帧长，建议 8192。
// 返回的句柄用于后续 ProcessPCM 与 FreeDetector。
func NewDetector(sampleRate, frameSize int) int {
	mu.Lock()
	defer mu.Unlock()
	nextID++
	det := pitch.NewDetector(pitch.DetectorConfig{
		SampleRate: sampleRate,
		FrameSize:  frameSize,
	})
	detectors[nextID] = det
	return nextID
}

// FreeDetector 释放句柄对应的检测器。
func FreeDetector(handle int) {
	mu.Lock()
	defer mu.Unlock()
	delete(detectors, handle)
}

// ProcessPCM 对一帧 PCM 音频提取音高，返回 JSON 字符串。
//
// pcm 为 float32 小端编码的样本（取值 [-1, 1]），长度必须为 frameSize*4 字节。
// 返回 JSON 结构：
//
//	{
//	  "frequency": 440.0,     // 基频 Hz，0 表示未检测到稳定音高
//	  "noteIndex": 9,         // 半音索引 C=0..B=11
//	  "octave": 4,            // 八度
//	  "cents": -0.3,          // 相对最近半音的音分偏差
//	  "noteName": "A4"        // 音名
//	}
func ProcessPCM(handle int, pcm []byte) string {
	mu.Lock()
	det := detectors[handle]
	mu.Unlock()
	if det == nil {
		return `{"error":"invalid handle"}`
	}

	frame := bytesToF32(pcm)
	res := det.Process(frame)

	// 未检测到音高时，返回 frequency=0 的结构，方便安卓端统一解析。
	out := map[string]interface{}{
		"frequency": res.Frequency,
	}
	if res.Frequency > 0 {
		out["noteIndex"] = res.NoteIndex
		out["octave"] = res.Octave
		out["cents"] = res.Cents
		out["noteName"] = res.NoteName
	}
	b, _ := json.Marshal(out)
	return string(b)
}

// JudgeTuning 判定用户频率相对某唱名标准音的偏差，返回 JSON 字符串。
//
// keyRoot：调性主音半音索引（C=0, C#=1, ... B=11）；solfege：唱名（"do".."si"）；
// octave：八度（C4 的 octave=4）；userFreq：用户实际频率（Hz，0 表示未检测到）。
// 返回 JSON 结构：
//
//	{
//	  "solfege": "la",
//	  "targetFreq": 440.0,
//	  "userFreq": 438.5,
//	  "targetNoteName": "A4",
//	  "cents": -5.9,
//	  "verdict": "音准",       // 音准/合格/偏高/偏低/未检测到音高
//	  "accurate": true
//	}
func JudgeTuning(keyRoot int, solfege string, octave int, userFreq float64) string {
	key := pitch.Key{RootNote: keyRoot}
	res := key.Judge(pitch.Solfege(solfege), octave, userFreq)

	out := map[string]interface{}{
		"solfege":        string(res.Solfege),
		"targetFreq":     res.TargetFreq,
		"userFreq":       res.UserFreq,
		"targetNoteName": res.TargetNoteName,
		"cents":          res.Cents,
		"verdict":        res.Verdict.String(),
		"accurate":       res.Accurate,
	}
	b, _ := json.Marshal(out)
	return string(b)
}

// StandardFrequency 查询某唱名在某调性、某八度下的标准频率（Hz）。
func StandardFrequency(keyRoot int, solfege string, octave int) float64 {
	key := pitch.Key{RootNote: keyRoot}
	return key.StandardFrequency(pitch.Solfege(solfege), octave)
}

// bytesToF32 将小端字节序列解码为 float32 切片。
func bytesToF32(b []byte) []float32 {
	n := len(b) / 4
	out := make([]float32, n)
	for i := 0; i < n; i++ {
		out[i] = math.Float32frombits(binary.LittleEndian.Uint32(b[i*4 : i*4+4]))
	}
	return out
}
