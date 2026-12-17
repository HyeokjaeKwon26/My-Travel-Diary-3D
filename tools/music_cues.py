"""Print the 10 ms onset indices for the local score. Requires FFmpeg and NumPy."""
import numpy as np
from pathlib import Path
import subprocess
import sys

audio = Path(__file__).resolve().parents[1] / "app/src/main/res/raw/traveler_memories.m4a"
decoder = sys.argv[1] if len(sys.argv) > 1 else "ffmpeg"
samples = subprocess.check_output([decoder, "-v", "error", "-i", str(audio), "-ac", "1", "-ar", "16000", "-f", "f32le", "-"])
windows = np.lib.stride_tricks.sliding_window_view(np.frombuffer(samples, "<f4"), 1024)[::160]
flux = []
for block in np.array_split(windows, 20):
    q = np.log1p(np.abs(np.fft.rfft(block * np.hanning(1024))) * 4)
    flux.extend(np.maximum(np.diff(q, axis=0, prepend=q[:1]), 0).mean(1))
a = np.asarray(flux)
peaks = []
for i in range(16, len(a) - 16):
    neighborhood = a[max(0, i - 150):i + 150]
    if a[i] == max(a[i - 7:i + 8]) and a[i] > neighborhood.mean() + .3 * neighborhood.std():
        peaks.append(i)
marks = []
for i in sorted(peaks, key=lambda k: -a[k]):
    if all(abs(i - j) >= 24 for j in marks):
        marks.append(i)
print(",".join(str(i + 3) for i in sorted(marks)))
