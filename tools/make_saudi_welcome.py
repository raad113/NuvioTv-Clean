"""
Three original Saudi-style welcome sounds for Nuvio Clean (3.2 s each), timed to the
curtain animation in ProfileWelcomeOverlay:
  0.00-0.45 s  curtains close
  0.60-1.70 s  curtains sweep open (the name appears from about 1.05 s)
  2.40-3.10 s  the sign zooms in and Home opens

Everything is synthesised here (no recordings, no samples):
  A  oud phrase in maqam Hijaz on D
  B  Ardah drums (big tabl and frame drums)
  C  Khaleeji hand claps and frame drum with a short oud riff (maqam Bayati)

Usage: python3 -I make_saudi_welcome.py <output folder>
"""
import subprocess
import sys
from pathlib import Path

import numpy as np
from scipy.signal import butter, sosfilt, fftconvolve

SR = 44100
LENGTH = 3.2
rng = np.random.default_rng(7)  # fixed seed: the same sound every run


# ---------- small helpers ----------

def silence(seconds=LENGTH):
    return np.zeros(int(SR * seconds))


def place(track, sound, at, gain=1.0):
    """Mix [sound] into [track] starting at [at] seconds."""
    start = int(at * SR)
    end = min(len(track), start + len(sound))
    if start < len(track):
        track[start:end] += gain * sound[: end - start]


def band(x, low, high, order=2):
    return sosfilt(butter(order, [low, high], btype="band", fs=SR, output="sos"), x)


def lowpass(x, cutoff, order=2):
    return sosfilt(butter(order, cutoff, btype="low", fs=SR, output="sos"), x)


def highpass(x, cutoff, order=2):
    return sosfilt(butter(order, cutoff, btype="high", fs=SR, output="sos"), x)


def reverb(x, seconds=1.2, mix=0.25):
    """A soft room: convolution with decaying, darkened noise."""
    n = int(SR * seconds)
    tail = rng.standard_normal(n) * np.exp(-np.linspace(0, 6, n))
    tail = highpass(lowpass(tail, 5000), 120)
    wet = fftconvolve(x, tail)[: len(x)]
    wet /= np.max(np.abs(wet)) + 1e-9
    return (1 - mix) * x + mix * wet * np.max(np.abs(x))


# ---------- instruments ----------

def oud(freq, seconds=1.2, bright=0.5):
    """Plucked oud string (Karplus-Strong) with a woody body resonance."""
    n = int(SR * seconds)
    period = SR / freq
    p = int(period)
    frac = period - p
    buf = rng.uniform(-1, 1, p)
    buf = lowpass(buf, 1500 + 4000 * bright)  # the risha (plectrum) attack
    out = np.zeros(n)
    decay = 0.996
    ring = list(buf)
    for i in range(n):
        a = ring[i % p]
        b = ring[(i + 1) % p]
        val = (1 - frac) * a + frac * b
        out[i] = val
        ring[i % p] = decay * 0.5 * (val + a)
    # body: a hollow, fretless wooden sound
    body = lowpass(band(out, 65, 2800) + 0.6 * band(out, 70, 330), 3200)
    env = np.exp(-np.linspace(0, 3.5, n))
    env[: int(0.004 * SR)] *= np.linspace(0, 1, int(0.004 * SR))
    return body * env


def tremolo(freq, seconds, rate=16):
    """The oud's risha tremolo: fast repeated plucks on one note."""
    track = np.zeros(int(SR * (seconds + 0.6)))
    count = int(seconds * rate)
    for k in range(count):
        g = 0.55 + 0.45 * (k % 2)  # down/up strokes
        place(track, oud(freq, 0.5, bright=0.35), k / rate, g * 0.6)
    return track


def tabl(pitch=58, seconds=1.4, gain=1.0):
    """The big Ardah drum: a deep falling boom with a skin slap."""
    n = int(SR * seconds)
    t = np.arange(n) / SR
    f = pitch + 70 * np.exp(-t * 18)
    phase = 2 * np.pi * np.cumsum(f) / SR
    boom = (np.sin(phase) + 0.45 * np.sin(2 * phase) + 0.15 * np.sin(3 * phase)) * np.exp(-t * 3.2)
    slap = band(rng.standard_normal(n), 200, 1200) * np.exp(-t * 40) * 0.5
    return gain * (boom + slap)


def tar(seconds=0.5, open_hit=True):
    """Frame drum (tar/duff): 'dum' in the middle, 'tak' at the edge."""
    n = int(SR * seconds)
    t = np.arange(n) / SR
    if open_hit:
        f = 95 + 60 * np.exp(-t * 30)
        body = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 9)
        skin = band(rng.standard_normal(n), 300, 2000) * np.exp(-t * 35) * 0.35
        return body + skin
    return band(rng.standard_normal(n), 900, 4500) * np.exp(-t * 55) * 0.9


def clap(people=5):
    """A group hand clap: a few slightly late single claps."""
    n = int(SR * 0.25)
    out = np.zeros(n)
    for _ in range(people):
        t = np.arange(n) / SR
        one = band(rng.standard_normal(n), 900, 2600) * np.exp(-t * 60)
        delay = int(rng.uniform(0, 0.014) * SR)
        out[delay:] += one[: n - delay] * rng.uniform(0.6, 1.0)
    return out / people * 1.6


def riq_roll(seconds):
    """Jingles shaken faster and louder: the curtains closing."""
    n = int(SR * seconds)
    t = np.arange(n) / SR
    jingle = band(rng.standard_normal(n), 5000, 12000)
    shake = 0.5 + 0.5 * np.sin(2 * np.pi * 22 * t)
    return jingle * shake * np.linspace(0.05, 0.6, n)


# ---------- the scales ----------

D3 = 146.83
CENT = 2 ** (1 / 1200)
# Hijaz on D: D Eb F# G A Bb C D
HIJAZ = [D3 * CENT ** c for c in (0, 100, 400, 500, 700, 800, 1000, 1200)]
# Bayati on D: D E(half-flat) F G A Bb C D, the E sits a quarter tone low
BAYATI = [D3 * CENT ** c for c in (0, 150, 300, 500, 700, 800, 1000, 1200)]


def finish(track, name, out_dir):
    track = highpass(reverb(track), 45)
    fade = int(0.25 * SR)
    track[-fade:] *= np.linspace(1, 0, fade)
    track /= np.max(np.abs(track)) + 1e-9
    track *= 0.89
    wav = out_dir / f"{name}.wav"
    ogg = out_dir / f"{name}.ogg"
    pcm = (track * 32767).astype(np.int16)
    import wave
    with wave.open(str(wav), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", str(wav),
                    "-c:a", "libvorbis", "-q:a", "5", str(ogg)], check=True)
    # A phone-friendly copy too (plays in any phone browser and WhatsApp)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", str(wav),
                    "-c:a", "aac", "-b:a", "160k", str(out_dir / f"{name}.m4a")], check=True)


# ---------- A: oud in Hijaz ----------

def option_a():
    s = silence()
    # Curtains close: a low open D, softly
    place(s, oud(D3 / 2, 1.0, 0.3), 0.0, 0.55)
    # Curtains open: the phrase climbs the Hijaz scale (the famous step Eb -> F#)
    steps = [0, 1, 2, 3, 4]
    for k, i in enumerate(steps):
        place(s, oud(HIJAZ[i], 0.9, 0.55), 0.60 + k * 0.12, 0.8)
    # The name appears: tremolo on A, turning down to G and F#
    place(s, tremolo(HIJAZ[4], 0.40), 1.10, 0.7)
    place(s, oud(HIJAZ[3], 0.6), 1.55, 0.7)
    place(s, oud(HIJAZ[2], 0.6), 1.70, 0.7)
    # Resolution on D with the low octave: warm and settled
    place(s, oud(HIJAZ[0], 1.6, 0.4), 1.90, 0.9)
    place(s, oud(D3 / 2, 1.6, 0.3), 1.90, 0.7)
    place(s, oud(HIJAZ[4] / 2, 1.4, 0.3), 1.93, 0.4)
    # The zoom: a light high flourish
    for k, i in enumerate([4, 5, 4, 7]):
        place(s, oud(HIJAZ[i] * 2, 0.6, 0.6), 2.40 + k * 0.08, 0.45)
    return s


# ---------- B: Ardah drums ----------

def option_b():
    s = silence()
    # Curtains close: frame drums roll, getting louder
    roll = np.arange(0, 0.45, 0.045)
    for k, at in enumerate(roll):
        place(s, tar(0.3, open_hit=(k % 2 == 0)), at, 0.25 + 0.6 * k / len(roll))
    # Curtains open: the slow, heavy Ardah beat  DUM . DUM DUM
    place(s, tabl(55, gain=1.0), 0.60)
    place(s, tar(), 0.60, 0.5)
    place(s, tabl(62, gain=0.7), 0.90)
    place(s, tabl(62, gain=0.8), 1.05)
    # The name: the strongest beat, with the frame drums together
    place(s, tabl(50, 1.6, gain=1.2), 1.30)
    place(s, tar(), 1.30, 0.8)
    place(s, tar(0.3, False), 1.45, 0.5)
    place(s, tabl(62, gain=0.7), 1.75)
    place(s, tar(0.3, False), 1.90, 0.5)
    place(s, tabl(62, gain=0.8), 2.05)
    place(s, tar(0.3, False), 2.20, 0.6)
    # The zoom: one great final boom
    place(s, tabl(46, 1.0, gain=1.4), 2.40)
    place(s, tar(), 2.40, 0.9)
    return s


# ---------- C: Khaleeji claps and duff with oud ----------

def option_c():
    s = silence()
    # Curtains close: a riq shake rising
    place(s, riq_roll(0.5), 0.0, 0.8)
    # A Gulf 6/8 groove from 0.6 s: claps x . . x . x
    eighth = 0.14
    bar = [1, 0, 0, 1, 0, 1]
    beat = 0
    t = 0.60
    while t < 2.38:
        if bar[beat % 6]:
            place(s, clap(), t, 0.65)
        if beat % 6 == 0:
            place(s, tar(), t, 0.8)
        elif beat % 6 == 3:
            place(s, tar(0.4, False), t, 0.55)
        beat += 1
        t += eighth
    # The oud riff over it, in Bayati (the soft, quarter-tone E)
    riff = [(0, 0.88), (2, 1.02), (3, 1.16), (4, 1.30), (3, 1.44), (1, 1.58), (2, 1.72), (0, 1.86)]
    for i, at in riff:
        place(s, oud(BAYATI[i], 0.8, 0.5), at, 0.75)
    # The zoom: everyone together on D
    place(s, clap(8), 2.40, 0.9)
    place(s, tar(), 2.40, 1.0)
    place(s, oud(BAYATI[0], 1.0, 0.4), 2.40, 0.9)
    place(s, oud(D3 / 2, 1.0, 0.3), 2.40, 0.7)
    place(s, oud(BAYATI[4], 1.0, 0.4), 2.42, 0.5)
    return s


if __name__ == "__main__":
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    finish(option_a(), "A-oud", out)
    finish(option_b(), "B-ardah", out)
    finish(option_c(), "C-khaleeji", out)
    print("made:", sorted(p.name for p in out.iterdir()))
