#!/usr/bin/env python3
"""用标准库合成芯片风音效，不依赖任何第三方音频素材。

用法: python tools/gen_audio.py
输出: app/src/main/res/raw/*.wav
"""

import math
import random
import struct
import wave
from pathlib import Path

RATE = 22050
OUT = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "res" / "raw"
OUT.mkdir(parents=True, exist_ok=True)


def write(name: str, samples):
    path = OUT / f"{name}.wav"
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", max(-32767, min(32767, int(s * 30000)))) for s in samples))
    print(f"{path.name}: {len(samples) / RATE:.2f}s")


def env(t: float, dur: float, attack: float = 0.008):
    if t < attack:
        return t / attack
    return max(0.0, 1.0 - (t - attack) / (dur - attack))


def tone(freq: float, dur: float, wave_type: str = "sine", vol: float = 0.5):
    n = int(dur * RATE)
    out = []
    for i in range(n):
        t = i / RATE
        phase = 2 * math.pi * freq * t
        if wave_type == "square":
            v = 1.0 if math.sin(phase) >= 0 else -1.0
        elif wave_type == "triangle":
            v = 2.0 / math.pi * math.asin(math.sin(phase))
        else:
            v = math.sin(phase)
        out.append(v * vol * env(t, dur))
    return out


def noise(dur: float, vol: float = 0.4, decay: float = 2.0):
    n = int(dur * RATE)
    out = []
    for i in range(n):
        t = i / RATE
        out.append(random.uniform(-1, 1) * vol * env(t, dur) * math.exp(-decay * t))
    return out


def mix(*parts):
    n = max(len(p) for p in parts)
    out = [0.0] * n
    for p in parts:
        for i, v in enumerate(p):
            out[i] += v
    return out


# 脚步：短促低频噪声
write("step", mix(noise(0.09, 0.35, 30), tone(110, 0.07, "triangle", 0.16)))

# 翻找：两段沙沙声
a = noise(0.11, 0.28, 12)
gap = [0.0] * int(0.03 * RATE)
write("search", a + gap + noise(0.13, 0.24, 10))

# 命中：方波下滑加噪声
hit = []
for i in range(int(0.16 * RATE)):
    t = i / RATE
    f = 320 - 1400 * t
    s = math.sin(2 * math.pi * f * t)
    hit.append((1.0 if s >= 0 else -1.0) * env(t, 0.16) * 0.32 + random.uniform(-1, 1) * 0.12 * env(t, 0.16))
write("hit", hit)

# 拾取：三音上行
write("loot", tone(523, 0.09, "triangle", 0.36) + tone(659, 0.09, "triangle", 0.36) + tone(784, 0.13, "triangle", 0.36))

# 撤离成功：大三和弦
write("extract", mix(tone(392, 0.45, "sine", 0.24), tone(494, 0.45, "sine", 0.2), tone(587, 0.45, "sine", 0.18)))

# 死亡：下行低音
death = []
for i in range(int(0.6 * RATE)):
    t = i / RATE
    f = 240 - 180 * (t / 0.6)
    death.append(math.sin(2 * math.pi * f * t) * env(t, 0.6, 0.02) * 0.42)
write("death", death)

# 按钮：短促点击
write("ui", tone(880, 0.035, "square", 0.14))

# 环境低鸣：4 秒无缝循环（首尾静音衔接）
n = RATE * 4
amb = []
for i in range(n):
    t = i / RATE
    fade = min(1.0, t / 0.3, (4.0 - t) / 0.3)
    v = math.sin(2 * math.pi * 55 * t) * 0.16 + math.sin(2 * math.pi * 82.5 * t) * 0.07
    amb.append(v * fade * (0.85 + 0.15 * math.sin(2 * math.pi * 0.25 * t)))
write("ambience", amb)
