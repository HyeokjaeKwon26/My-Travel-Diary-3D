"""빛이 머문 자리. Render an original 24-bar miniature with NumPy, SciPy and FFmpeg.
Run python tools/generate_gallery_music.py from the project root. No input samples.
"""
import os
import subprocess
from pathlib import Path

import numpy as np
from scipy.signal import fftconvolve

sr = 44100
beat = 60 / 72
length = round(96 * beat * sr)
mix = np.zeros((length, 2))
rng = np.random.default_rng(117)
# D major, eight bars each of statement, bridge and return.
voicings = [
    (38, 45, 54, 61, 64), (33, 45, 52, 59, 61), (35, 42, 50, 57, 61), (31, 43, 50, 59, 62),
    (42, 49, 54, 57, 64), (35, 42, 50, 57, 62), (40, 47, 55, 59, 62), (33, 45, 52, 57, 62),
]
score = [0, 1, 2, 3, 4, 5, 6, 7, 3, 0, 6, 5, 3, 4, 6, 7, 0, 1, 2, 3, 6, 7, 0, 7]
melody = [
    "0:69 1.5:73 2:76 3:74", "0:73 2:71 3.5:69", "0:66 2.5:69 3:73", "0:71 2:69",
    "0.5:69 1:73 2.5:76", "0:78 2:76 3:74", "0:71 1.5:69 2:67", "0:66 1:64 3:64",
    "0:67 1:71 2:74 3.5:76", "0:78 2:76 3:74", "0:79 1.5:78 2:76", "0:74 2.5:73 3:71",
    "0:74 1:71 2.5:69", "0:73 2:69 3:66", "0:64 1.5:67 2:71", "0:69 2:64 3.5:66",
    "0:69 1.5:73 2:76 3:74", "0:73 2:71 3:69", "0:78 1.5:76 2:74", "0:71 2.5:69 3:67",
    "0:64 1.5:67 2:71", "0:69 2:64 3:61", "0:62 2:66 3:69", "0:64 2.5:61",
]


def note(when, key, level, sustained=False):
    start = round(sr * (when * beat + rng.uniform(.009, .034)))
    t = np.arange(sr * 6) / sr
    phase = 2 * np.pi * (440 * 2 ** ((key - 69) / 12)) * t
    if sustained:
        wave = np.sin(phase) + .45 * np.sin(phase * 1.002) + .16 * np.sin(phase * 2)
        wave *= np.sin(np.pi * np.minimum(t / 5.4, 1)) ** 2
    else:
        # A soft hammer, paired slightly detuned strings and a short damper tail.
        wave = sum(gain * np.sin(phase * h * (1 + .00008 * h * h)) * np.exp(-.62 * h * t)
                   for h, gain in enumerate([1, .32, .13, .055, .03], 1))
        wave += .42 * np.sin(phase * 1.0014) * np.exp(-.8 * t)
        wave *= (1 - np.exp(-140 * t)) * np.exp(-2.8 * np.maximum(t - 2.4, 0))
    pan = np.clip((key - 58) / 95 + rng.uniform(-.08, .08), -.32, .32)
    stereo = (wave * level * rng.uniform(.94, 1.05))[:, None] * [1 - pan, 1 + pan]
    n = min(len(wave), length - start)
    mix[start:start+n] += stereo[:n]
    mix[:len(wave)-n] += stereo[n:]


for bar, chord in enumerate(score):
    base = 4 * bar
    keys = voicings[chord]
    for i, key in enumerate(keys):
        offset = (0, .5, 1, 2, 3)[i] if bar % 2 == 0 else (0, .5, 1.5, 2, 2.5)[i]
        note(base + offset, key, (.44, .21, .27, .22, .17)[i])
        if i in (1, 2, 3):
            note(base, key, .065 if 7 < bar < 16 else .043, True)
    for item in melody[bar].split():
        offset, pitch = item.split(':')
        note(base + float(offset), int(pitch), .47 if offset == '0' else .38)

# Circular convolution preserves the room tail across the end of the loop.
for channel in range(2):
    t = np.arange(3 * sr) / sr
    room = rng.normal(size=t.size) * np.exp(-3.1 * t) * (t > .032)
    wet = fftconvolve(mix[:, channel], room / np.linalg.norm(room))
    wet[:len(wet)-length] += wet[length:]
    mix[:, channel] += .23 * wet[:length]
mix *= .65 / np.max(np.abs(mix))
target = Path("app/src/main/res/raw/gallery_light.m4a")
subprocess.run([os.getenv("FFMPEG", "ffmpeg"), "-v", "error", "-y", "-f", "f32le",
                "-ar", str(sr), "-ac", "2", "-i", "-", "-c:a", "aac", "-b:a", "112k",
                "-movflags", "+faststart", str(target)], input=mix.astype("<f4").tobytes(), check=True)
