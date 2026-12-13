// pitchdemo 是音高识别引擎的命令行演示程序。
//
// 用法：
//
//	pitchdemo <input.wav> [target_solfege] [key_root] [octave]
//
// 示例：
//
//	pitchdemo voice.wav          # 仅识别音高，逐帧输出频率/音名
//	pitchdemo voice.wav do 0 4   # 以 C 大调 do=C4 为目标，输出音准判定
//
// 支持的输入：PCM 16-bit 单声道 WAV（44.1kHz 最佳，会自动重采样处理）。
package main

import (
	"encoding/binary"
	"fmt"
	"math"
	"os"
	"sort"
	"strconv"

	"trainer/engine/pitch"
)

func main() {
	if len(os.Args) < 2 {
		fmt.Fprintln(os.Stderr, "用法: pitchdemo <input.wav> [solfege] [key_root] [octave]")
		fmt.Fprintln(os.Stderr, "  solfege: do/re/mi/fa/so/la/si（可选）")
		fmt.Fprintln(os.Stderr, "  key_root: 0=C,1=C#,2=D,...11=B（默认 0=C）")
		fmt.Fprintln(os.Stderr, "  octave: 默认 4")
		os.Exit(1)
	}

	wavPath := os.Args[1]
	targetSolfege := ""
	keyRoot := 0
	octave := 4
	if len(os.Args) >= 3 {
		targetSolfege = os.Args[2]
	}
	if len(os.Args) >= 4 {
		keyRoot, _ = strconv.Atoi(os.Args[3])
	}
	if len(os.Args) >= 5 {
		octave, _ = strconv.Atoi(os.Args[4])
	}

	// 读取 WAV
	sampleRate, samples, err := readWav(wavPath)
	if err != nil {
		fmt.Fprintf(os.Stderr, "读取 WAV 失败: %v\n", err)
		os.Exit(1)
	}
	fmt.Printf("WAV: %d Hz, %d 采样（%.2f 秒）\n", sampleRate, len(samples), float64(len(samples))/float64(sampleRate))

	// 创建检测器
	det := pitch.NewDetector(pitch.DetectorConfig{
		SampleRate: sampleRate,
		FrameSize:  8192,
	})

	// 分帧识别
	frameSize := 8192
	hop := 4096 // 50% 重叠
	var results []pitch.Result
	for i := 0; i+frameSize <= len(samples); i += hop {
		frame := samples[i : i+frameSize]
		res := det.Process(frame)
		results = append(results, res)
	}

	// 输出
	fmt.Printf("\n%-8s %-10s %-8s %-8s %s\n", "时间", "频率(Hz)", "音名", "偏差(音分)", "判定")
	fmt.Println("--------------------------------------------------------")

	targetFreq := 0.0
	if targetSolfege != "" {
		targetFreq = pitch.Key{RootNote: keyRoot}.StandardFrequency(pitch.Solfege(targetSolfege), octave)
		fmt.Printf("目标音: %s (标准频率 %.2f Hz)\n", targetSolfege, targetFreq)
		fmt.Println("--------------------------------------------------------")
	}

	// 统计有效音高帧（排除静音）
	var validFreqs []float64
	for i, r := range results {
		t := float64(i*hop) / float64(sampleRate)
		if r.Frequency <= 0 {
			if targetSolfege != "" {
				fmt.Printf("%-8.2f %-10s %-8s %-8s %s\n", t, "--", "--", "--", "静音")
			}
			continue
		}
		validFreqs = append(validFreqs, r.Frequency)

		cents := fmt.Sprintf("%+.1f", r.Cents)
		verdict := ""
		if targetSolfege != "" {
			tr := pitch.Key{RootNote: keyRoot}.Judge(pitch.Solfege(targetSolfege), octave, r.Frequency)
			verdict = tr.Verdict.String()
		}
		fmt.Printf("%-8.2f %-10.2f %-8s %-8s %s\n", t, r.Frequency, r.NoteName, cents, verdict)
	}

	// 汇总
	if len(validFreqs) > 0 {
		sort.Float64s(validFreqs)
		median := validFreqs[len(validFreqs)/2]
		mean := 0.0
		for _, f := range validFreqs {
			mean += f
		}
		mean /= float64(len(validFreqs))

		fmt.Println("\n=== 汇总 ===")
		fmt.Printf("有效音高帧: %d / %d\n", len(validFreqs), len(results))
		fmt.Printf("平均频率: %.2f Hz\n", mean)
		fmt.Printf("中位频率: %.2f Hz\n", median)

		if targetFreq > 0 {
			centsMean := 1200 * math.Log2(mean/targetFreq)
			centsMedian := 1200 * math.Log2(median/targetFreq)
			fmt.Printf("平均偏差: %+.1f 音分\n", centsMean)
			fmt.Printf("中位偏差: %+.1f 音分\n", centsMedian)
		}
	}
}

// readWav 读取 PCM WAV 文件，返回采样率与归一化到 [-1,1] 的 float32 样本。
// 支持 8/16/24/32-bit 整数 PCM，1/2 声道（多声道取第一声道）。
func readWav(path string) (sampleRate int, samples []float32, err error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return 0, nil, err
	}
	if len(data) < 44 || string(data[0:4]) != "RIFF" || string(data[8:12]) != "WAVE" {
		return 0, nil, fmt.Errorf("不是有效的 WAV 文件")
	}

	// 解析 chunk
	var audioFormat uint16
	var numChannels uint16
	var bitsPerSample uint16
	var dataBytes []byte

	pos := 12
	for pos+8 <= len(data) {
		chunkID := string(data[pos : pos+4])
		chunkSize := int(binary.LittleEndian.Uint32(data[pos+4 : pos+8]))
		body := data[pos+8 : pos+8+chunkSize]
		switch chunkID {
		case "fmt ":
			audioFormat = binary.LittleEndian.Uint16(body[0:2])
			numChannels = binary.LittleEndian.Uint16(body[2:4])
			sampleRate = int(binary.LittleEndian.Uint32(body[4:8]))
			bitsPerSample = binary.LittleEndian.Uint16(body[14:16])
		case "data":
			dataBytes = body
		}
		pos += 8 + chunkSize
		if chunkSize%2 == 1 {
			pos++ // 对齐
		}
	}

	if audioFormat != 1 {
		return 0, nil, fmt.Errorf("仅支持 PCM 格式（audioFormat=%d）", audioFormat)
	}
	if dataBytes == nil {
		return 0, nil, fmt.Errorf("未找到 data chunk")
	}

	bytesPerSample := int(bitsPerSample / 8)
	frameBytes := int(numChannels) * bytesPerSample
	totalFrames := len(dataBytes) / frameBytes

	samples = make([]float32, 0, totalFrames)
	for i := 0; i < totalFrames; i++ {
		offset := i * frameBytes // 取第一声道
		var v float64
		switch bitsPerSample {
		case 8:
			v = float64(int8(dataBytes[offset] ^ 0x80)) / 128.0
		case 16:
			v = float64(int16(binary.LittleEndian.Uint16(dataBytes[offset:offset+2]))) / 32768.0
		case 24:
			b := dataBytes[offset : offset+3]
			val := int32(b[0]) | int32(b[1])<<8 | int32(b[2])<<16
			if val&0x800000 != 0 {
				val -= 0x1000000
			}
			v = float64(val) / 8388608.0
		case 32:
			v = float64(int32(binary.LittleEndian.Uint32(dataBytes[offset:offset+4]))) / 2147483648.0
		default:
			return 0, nil, fmt.Errorf("不支持的位深 %d", bitsPerSample)
		}
		samples = append(samples, float32(v))
	}
	return sampleRate, samples, nil
}
