# -*- coding: utf-8 -*-
"""
生成模拟真实人声的测试 WAV 文件，用于验证音高识别引擎在非理想信号下的鲁棒性。
特点：颤音(vibrato) + 振幅包络(attack/decay/release) + 谐波泛音 + 可选白噪声。
零第三方依赖（仅标准库 wave/math/struct/random）。
"""
import wave
import math
import struct
import random
import os

SAMPLE_RATE = 44100


def note_freq(solfege, octave=4):
    """solfege: do/re/mi/fa/so/la/si -> 频率（基于 C 大调，A4=440）。"""
    semitone = {"do": 0, "re": 2, "mi": 4, "fa": 5, "so": 7, "la": 9, "si": 11}[solfege]
    # midi 号：C4=60, A4=69
    midi = 60 + octave * 0  # C4 基准
    # C4 的 midi = 60，往上加半音
    midi = 60 + semitone + (octave - 4) * 12
    return 440.0 * (2.0 ** ((midi - 69) / 12.0))


def envelope(t, dur, attack=0.08, release=0.15):
    """振幅包络：起音 → 稳态 → 释音。"""
    if t < attack:
        return t / attack
    if t > dur - release:
        return max(0.0, (dur - t) / release)
    return 1.0


def synth_vocal(freq, dur, sample_rate=SAMPLE_RATE,
                vibrato_rate=5.0, vibrato_depth_cents=30,
                harmonics=(1.0, 0.5, 0.3, 0.15, 0.08),
                noise_amp=0.0, seed=None):
    """合成带颤音/包络/泛音的类人声信号。"""
    if seed is not None:
        random.seed(seed)
    n = int(dur * sample_rate)
    samples = []
    phase = 0.0
    vibrato_depth = (2.0 ** (vibrato_depth_cents / 1200.0)) - 1.0  # 转成频率调制深度比
    for i in range(n):
        t = i / sample_rate
        # 颤音调制频率
        vib = 1.0 + vibrato_depth * math.sin(2 * math.pi * vibrato_rate * t)
        f_inst = freq * vib
        phase += 2 * math.pi * f_inst / sample_rate
        if phase > 2 * math.pi:
            phase -= 2 * math.pi
        # 基频 + 谐波
        s = 0.0
        for k, amp in enumerate(harmonics, start=1):
            s += amp * math.sin(k * phase)
        s *= envelope(t, dur)
        if noise_amp > 0.0:
            s += noise_amp * (random.random() * 2 - 1)
        # 限幅
        s = max(-1.0, min(1.0, s))
        samples.append(s)
    return samples


def write_wav(path, samples, sample_rate=SAMPLE_RATE):
    with wave.open(path, "w") as w:
        w.setnchannels(1)
        w.setsampwidth(2)  # 16-bit
        w.setframerate(sample_rate)
        data = b"".join(
            struct.pack("<h", int(max(-32768, min(32767, s * 32767))))
            for s in samples
        )
        w.writeframes(data)


def main():
    out_dir = os.path.dirname(os.path.abspath(__file__))
    tests = {
        # 文件名: (音名, 八度, 时长, 颤音深度cents, 噪声幅度, 说明)
        "vocal_do4.wav": ("do", 4, 2.0, 30, 0.0, "C4 颤音30音分"),
        "vocal_la4.wav": ("la", 4, 2.0, 30, 0.0, "A4 颤音30音分"),
        "vocal_si4_vibrato.wav": ("si", 4, 2.5, 50, 0.0, "B4 强颤音50音分"),
        "vocal_so4_noise.wav": ("so", 4, 2.0, 20, 0.02, "G4 颤音+噪声"),
        "vocal_scale_seq.wav": None,  # 特殊：do-re-mi 序列
    }
    for fname, spec in tests.items():
        path = os.path.join(out_dir, fname)
        if spec is None:
            # 音阶序列：do re mi fa so la si 各 0.5s，用于序列识别
            seq = []
            for s in ["do", "re", "mi", "fa", "so", "la", "si"]:
                seq.extend(synth_vocal(note_freq(s, 4), 0.5, vibrato_depth_cents=25, seed=1))
            write_wav(path, seq)
            print(f"生成 {fname}: 音阶序列 do-re-mi-fa-so-la-si")
            continue
        solfege, octave, dur, vib, noise, desc = spec
        freq = note_freq(solfege, octave)
        samples = synth_vocal(freq, dur, vibrato_depth_cents=vib, noise_amp=noise, seed=42)
        write_wav(path, samples)
        print(f"生成 {fname}: {solfege}{octave} = {freq:.2f} Hz ({desc})")


if __name__ == "__main__":
    main()
