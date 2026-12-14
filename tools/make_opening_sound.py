"""
Original opening sound for Nuvio Clean (4.0 s), made by code. Timed to the opening
animation (CleanStreamOpeningIntro); nothing is taken from another app's intro.

  0.00-1.05 s  the logo's outline traces round in light -> deep swell, rising shimmer
  1.05 s       the logo fills                           -> deep cinematic hit + glassy ding
  1.25-2.00 s  "nuvio clean" rises                      -> warm wide chord
  1.80-2.50 s  the light flare sweeps                   -> sparkle going up
  2.75-3.40 s  everything zooms towards the viewer      -> soft whoosh out, the chord rings off

Usage: python3 -I make_opening_sound.py <output folder>
"""
import subprocess
import sys
import wave
from pathlib import Path

import numpy as np
from scipy.signal import butter, sosfilt, fftconvolve

SR = 44100
LENGTH = 4.0
rng = np.random.default_rng(11)
T = np.arange(int(SR * LENGTH)) / SR


def bandpass(x, low, high):
    return sosfilt(butter(2, [low, high], btype="band", fs=SR, output="sos"), x)


def highpass(x, cutoff):
    return sosfilt(butter(2, cutoff, btype="high", fs=SR, output="sos"), x)


def lowpass(x, cutoff):
    return sosfilt(butter(2, cutoff, btype="low", fs=SR, output="sos"), x)


def envelope(points):
    """Piecewise-linear envelope from (time, level) points."""
    times, levels = zip(*points)
    return np.interp(T, times, levels)


def swept_noise(start, end, f_from, f_to, shape):
    """A whoosh: noise through a band that slides from f_from to f_to."""
    n = int((end - start) * SR)
    noise = rng.standard_normal(n)
    out = np.zeros(n)
    steps = 40
    edges = np.linspace(0, n, steps + 1).astype(int)
    for k in range(steps):
        f = f_from * (f_to / f_from) ** (k / steps)
        chunk = bandpass(noise[max(0, edges[k] - 2000): edges[k + 1]], f * 0.6, min(f * 1.6, 18000))
        out[edges[k]: edges[k + 1]] = chunk[-(edges[k + 1] - edges[k]):]
    track = np.zeros_like(T)
    i = int(start * SR)
    track[i: i + n] = out * shape(np.linspace(0, 1, n))
    return track


def bell(freq, at, decay=1.6, gain=1.0):
    """A glassy bell: a few inharmonic partials with a fast, soft attack."""
    out = np.zeros_like(T)
    t = T - at
    on = t >= 0
    for ratio, g in ((1.0, 1.0), (2.76, 0.35), (5.40, 0.12), (8.93, 0.05)):
        out[on] += g * np.sin(2 * np.pi * freq * ratio * t[on]) * np.exp(-t[on] * decay * ratio ** 0.5)
    attack = np.clip(t / 0.004, 0, 1)
    return gain * out * attack


def pad(freqs, start, end, gain=1.0):
    """A warm chord: slightly detuned sines, soft attack and release."""
    out = np.zeros_like(T)
    for f in freqs:
        for detune in (-0.25, 0.0, 0.25):
            out += np.sin(2 * np.pi * (f + detune) * T + rng.uniform(0, 6.28))
    env = envelope([(0, 0), (start, 0), (start + 0.25, 1), (end - 0.5, 0.8), (end, 0), (LENGTH, 0)])
    return gain * lowpass(out, 3000) * env / (3 * len(freqs))


def make():
    s = np.zeros_like(T)

    # 1. A deep swell under the outline trace (low D with its fifth, slowly opening)
    swell = np.zeros_like(T)
    for f, g in ((36.7, 1.0), (73.4, 0.6), (110.0, 0.3)):
        swell += g * np.sin(2 * np.pi * f * T + rng.uniform(0, 6.28))
    swell = lowpass(swell, 400) * envelope([(0, 0), (0.1, 0.05), (1.0, 1.0), (1.1, 0.0), (LENGTH, 0)])
    s += 0.30 * swell

    # Shimmer rising with the trace: glassy partials with a light tremolo
    shimmer = np.zeros_like(T)
    for f in (1174.7, 1760.0, 2349.3, 3520.0):
        shimmer += np.sin(2 * np.pi * f * T + rng.uniform(0, 6.28)) * (0.6 + 0.4 * np.sin(2 * np.pi * rng.uniform(5, 9) * T))
    shimmer *= envelope([(0, 0), (0.15, 0.0), (1.0, 1.0), (1.1, 0.3), (2.2, 0.0), (LENGTH, 0)])
    s += 0.045 * shimmer
    s += 0.26 * swept_noise(0.1, 1.07, 250, 7000, lambda x: x ** 2.4)

    # 2. The logo fills at 1.05 s: a deep boom with a soft click on top and a glassy ding (D major)
    hit = np.zeros_like(T)
    t = T - 1.05
    on = t >= 0
    f = 38 + 70 * np.exp(-t[on] * 22)
    hit[on] = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t[on] * 3.2)
    s += 0.70 * hit
    s += 0.22 * highpass(rng.standard_normal(len(T)), 2500) * np.exp(-np.clip(t, 0, None) * 50) * on
    s += 0.28 * bell(1174.7, 1.05, 1.1)
    s += 0.12 * bell(1760.0, 1.05, 1.3)

    # 3. A warm, wide chord as the name rises (D, F#, A, D), ringing off at the end
    s += 0.34 * pad((146.8, 185.0, 220.0, 293.7), 1.1, 3.95)

    # 4. Sparkle with the light flare: quick bell notes going up
    for k, note in enumerate((1760.0, 2349.3, 2960.0, 3520.0)):
        s += 0.07 * bell(note, 1.85 + k * 0.13, 2.6)
    s += 0.07 * swept_noise(1.8, 2.55, 4000, 12000, lambda x: np.sin(np.pi * x))

    # 5. Soft whoosh out as the logo zooms away
    s += 0.16 * swept_noise(2.7, 3.45, 5000, 900, lambda x: np.sin(np.pi * x) ** 1.5)

    # A soft room
    n = int(SR * 1.0)
    tail = highpass(lowpass(rng.standard_normal(n) * np.exp(-np.linspace(0, 6, n)), 6000), 200)
    wet = fftconvolve(s, tail)[: len(s)]
    s = 0.8 * s + 0.2 * wet * np.max(np.abs(s)) / (np.max(np.abs(wet)) + 1e-9)

    s = highpass(s, 30)
    fade = int(0.25 * SR)
    s[-fade:] *= np.linspace(1, 0, fade)
    return s / (np.max(np.abs(s)) + 1e-9) * 0.89


def save(track, out_dir, name):
    wav = out_dir / f"{name}.wav"
    with wave.open(str(wav), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes((track * 32767).astype(np.int16).tobytes())
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", str(wav), "-c:a", "libvorbis", "-q:a", "5", str(out_dir / f"{name}.ogg")], check=True)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", str(wav), "-c:a", "aac", "-b:a", "160k", str(out_dir / f"{name}.m4a")], check=True)


if __name__ == "__main__":
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    save(make(), out, "nuvio_clean_opening")
    print("made", sorted(p.name for p in out.iterdir()))
