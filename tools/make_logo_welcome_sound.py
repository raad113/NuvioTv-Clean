"""
Original "Shimmer" welcome sound for Nuvio Clean (7.0 s), made by code.
The owner liked the feel of a stock logo-reveal video (shimmer, whoosh, soft hit) but
its sound is not ours to use, so this one is new. Timed to the curtain welcome
(ProfileWelcomeOverlay):

  0.00-0.45 s  the curtains close                 -> soft low whoosh
  0.60-1.70 s  they open; picture and name fly in -> shimmer swelling, rising whoosh
  1.70 s       the pieces snap into place         -> soft low hit + glassy ding
  2.00-3.10 s  the lines fade in, light flare     -> warm chord, sparkle on the flare
  3.10-6.10 s  the sign stays to be read          -> the chord rings on softly
  6.10-6.80 s  the sign zooms, the pelmet lifts   -> gentle whoosh out

Usage: python3 -I make_logo_welcome_sound.py <output folder>
"""
import subprocess
import sys
import wave
from pathlib import Path

import numpy as np
from scipy.signal import butter, sosfilt, fftconvolve

SR = 44100
LENGTH = 7.0
rng = np.random.default_rng(5)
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

    # 0. The curtains close: a soft, low whoosh
    s += 0.16 * swept_noise(0.0, 0.5, 2500, 500, lambda x: np.sin(np.pi * x) ** 1.5)

    # 1. Shimmer while the pieces fly in: high glassy partials with a slow tremolo
    shimmer = np.zeros_like(T)
    for f in (1318.5, 1760.0, 2637.0, 3520.0, 4698.6):
        shimmer += np.sin(2 * np.pi * f * T + rng.uniform(0, 6.28)) * (0.6 + 0.4 * np.sin(2 * np.pi * rng.uniform(5, 9) * T))
    shimmer *= envelope([(0, 0), (0.6, 0.0), (0.75, 0.25), (1.65, 1.0), (1.75, 0.35), (3.0, 0.0), (LENGTH, 0)])
    s += 0.05 * shimmer

    # 2. Rising whoosh into the landing
    s += 0.30 * swept_noise(0.6, 1.72, 300, 6000, lambda x: x ** 2.2)

    # 3. The landing at 1.7 s: a soft low hit and a glassy ding (A major)
    hit = np.zeros_like(T)
    t = T - 1.7
    on = t >= 0
    f = 48 + 60 * np.exp(-t[on] * 25)
    hit[on] = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t[on] * 6)
    s += 0.55 * hit
    s += 0.25 * highpass(rng.standard_normal(len(T)), 2000) * np.exp(-np.clip(t, 0, None) * 45) * on
    s += 0.30 * bell(880.0, 1.7, 1.2)
    s += 0.15 * bell(1318.5, 1.7, 1.4)

    # 4. Warm chord under the name (A, C#, E, A)
    s += 0.30 * pad((220.0, 277.2, 329.6, 440.0), 1.75, 6.85)

    # 5. Sparkle as the light flare sweeps (2.30-3.10 s): quick high bell notes going up
    for k, note in enumerate((1760.0, 2217.5, 2637.0, 3520.0)):
        s += 0.08 * bell(note, 2.33 + k * 0.15, 2.5)
    s += 0.08 * swept_noise(2.3, 3.15, 4000, 12000, lambda x: np.sin(np.pi * x))

    # 6. Gentle whoosh out as Home appears
    s += 0.18 * swept_noise(6.05, 6.9, 5000, 900, lambda x: np.sin(np.pi * x) ** 1.5)

    # A soft room
    n = int(SR * 1.2)
    tail = highpass(lowpass(rng.standard_normal(n) * np.exp(-np.linspace(0, 6, n)), 6000), 200)
    wet = fftconvolve(s, tail)[: len(s)]
    s = 0.8 * s + 0.2 * wet * np.max(np.abs(s)) / (np.max(np.abs(wet)) + 1e-9)

    s = highpass(s, 40)
    fade = int(0.2 * SR)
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
    save(make(), out, "nuvio_clean_welcome_logo")
    print("made", sorted(p.name for p in out.iterdir()))
