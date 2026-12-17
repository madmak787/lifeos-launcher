"""Original soft tones for LIFE.OS: mallet, plucked and glass timbres, composed here (no samples).
Writes 44.1 kHz mono WAVs to out/, then ffmpeg makes OGG Vorbis at quality 2 (about 70 kbit/s mono, plenty for
these soft tones): for f in out/*.wav; do ffmpeg -i $f -c:a libvorbis -q:a 2 res/raw/tone_$(basename $f .wav).ogg; done"""
import numpy as np, os, wave
SR = 44100
OUT = '/tmp/tones/out'; os.makedirs(OUT, exist_ok=True)
rng = np.random.default_rng(7)

def note(n):  # MIDI number -> Hz
    return 440.0 * 2 ** ((n - 69) / 12)

def env(t, attack, decay):
    a = np.clip(t / attack, 0, 1)
    a = a * a * (3 - 2 * a)  # smooth start, no click
    return a * np.exp(-t / decay)

def modal(f, dur, partials, vel=1.0, attack=0.004, noise=0.0):
    """Sum of decaying sine partials: (ratio, amp, decay seconds)."""
    t = np.arange(int(dur * SR)) / SR
    y = np.zeros_like(t)
    for r, a, d in partials:
        if f * r > SR * 0.45: continue
        y += a * np.sin(2 * np.pi * f * r * t + rng.uniform(0, 6.28)) * env(t, attack, d)
    if noise:
        n = rng.standard_normal(len(t)) * np.exp(-t / 0.004) * noise * 0.5
        k = np.exp(-np.arange(40) / 10.0); k /= k.sum()
        y += np.convolve(n, k, 'same')   # soft, dark mallet thump
    return release(y) * vel

def release(y, ms=60):
    # Every voice fades out at its end, so nothing is cut off with a click.
    n = min(len(y), int(ms * SR / 1000)); y = y.copy(); y[-n:] *= np.cos(np.linspace(0, np.pi / 2, n)) ** 2; return y

def kalimba(f, dur=2.2, vel=1.0):
    return modal(f, dur, [(1, 1.0, 0.9), (2.0, 0.08, 0.35), (5.4, 0.22, 0.12), (11.9, 0.06, 0.05)], vel, 0.003, 0.15)
def marimba(f, dur=1.6, vel=1.0):
    return modal(f, dur, [(1, 1.0, 0.55), (3.93, 0.32, 0.12), (9.9, 0.08, 0.04)], vel, 0.003, 0.25)
def glass(f, dur=3.5, vel=1.0):
    return modal(f, dur, [(1, 1.0, 1.6), (2.756, 0.35, 0.9), (5.404, 0.16, 0.45), (8.933, 0.06, 0.25)], vel, 0.006)
def vibes(f, dur=3.0, vel=1.0):
    y = modal(f, dur, [(1, 1.0, 1.4), (4.0, 0.25, 0.4), (10.0, 0.05, 0.1)], vel, 0.004, 0.08)
    t = np.arange(len(y)) / SR
    return release(y * (1 - 0.22 * (0.5 + 0.5 * np.sin(2 * np.pi * 5.2 * t))))   # vibraphone tremolo
def keys(f, dur=2.5, vel=1.0):
    """Warm electric-piano-like tone (2-op FM)."""
    t = np.arange(int(dur * SR)) / SR
    mod = 1.6 * np.exp(-t / 0.35) * np.sin(2 * np.pi * f * t)
    y = np.sin(2 * np.pi * f * t + mod) * env(t, 0.005, 0.9) + 0.15 * np.sin(2 * np.pi * f * 2 * t) * env(t, 0.005, 0.3)
    return release(y) * vel
def wood(f, dur=0.25, vel=1.0):
    return modal(f, dur, [(1, 1.0, 0.05), (2.3, 0.4, 0.03), (4.1, 0.15, 0.015)], vel, 0.0015, 0.2)
def pad(freqs, dur, swell=3.0, vel=0.25):
    t = np.arange(int(dur * SR)) / SR
    y = np.zeros_like(t)
    for f in freqs:
        for det in (-0.12, 0.0, 0.12):   # gently detuned voices
            y += np.sin(2 * np.pi * f * 2 ** (det / 12) * t + rng.uniform(0, 6.28))
    a = np.clip(t / swell, 0, 1); r = np.clip((dur - t) / 1.5, 0, 1)
    return y / (3 * len(freqs)) * a * a * r * vel
def droplet(f0, dur=0.5, vel=1.0):
    t = np.arange(int(dur * SR)) / SR
    f = f0 * (1 + 0.9 * np.exp(-t / 0.03))          # quick upward-to-settled pitch, like a drop
    ph = 2 * np.pi * np.cumsum(f) / SR
    return release(np.sin(ph) * env(t, 0.002, 0.09)) * vel

def place(buf, x, at):
    i = int(at * SR); n = min(len(x), len(buf) - i)
    if n > 0: buf[i:i + n] += x[:n]

def reverb(y, size=1.6, mix=0.22):
    """Convolution with a short, soft decaying noise tail (a small warm room)."""
    n = int(size * SR); t = np.arange(n) / SR
    ir = rng.standard_normal(n) * np.exp(-t / (size / 5))
    ir = np.convolve(ir, np.ones(30) / 30, 'same')   # darker tail
    ir /= np.sqrt(np.sum(ir ** 2))
    L = len(y) + n
    wet = np.fft.irfft(np.fft.rfft(y, L) * np.fft.rfft(ir, L), L)
    out = np.concatenate([y, np.zeros(n)]) * (1 - mix) + wet * mix
    return out

def finish(y, name, peak=0.7, tail=True, loopfade=0.0):
    y = reverb(y) if tail else y
    # trim trailing silence
    a = np.abs(y); idx = np.where(a > 2e-3 * a.max())[0]
    y = y[:idx[-1] + 1] if len(idx) else y
    # gentle high-cut so nothing is piercing
    k = np.exp(-np.arange(12) / 3.0); k /= k.sum(); y = np.convolve(y, k, 'same')
    y = y / np.max(np.abs(y)) * peak
    if loopfade: f = int(loopfade * SR); y[-f:] *= np.linspace(1, 0, f)
    pcm = (np.clip(y, -1, 1) * 32767).astype('<i2')
    with wave.open(f'{OUT}/{name}.wav', 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes(pcm.tobytes())
    print(name, f'{len(y) / SR:.1f}s')

# Pentatonic and chord helpers (MIDI)
C, D, E, G, A = 60, 62, 64, 67, 69

# ---------------- Ringtones (repeat as the call rings) ----------------
def daybreak():   # kalimba, C major pentatonic, two phrases + soft pad
    b = np.zeros(int(14 * SR))
    mel = [(0, 72), (0.3, 76), (0.6, 79), (1.2, 81), (1.5, 79), (1.8, 76), (2.4, 74), (3.0, 72),
           (3.6, 72), (3.9, 76), (4.2, 79), (4.8, 84), (5.1, 81), (5.4, 79), (6.0, 76), (6.6, 79)]
    for rep in range(2):
        for t, n in mel: place(b, kalimba(note(n), vel=0.9 if rep == 0 else 0.8), t + rep * 7.2)
    for t, ch in [(0, [48, 55, 64]), (3.6, [45, 52, 60]), (7.2, [48, 55, 64]), (10.8, [43, 50, 59])]:
        place(b, pad([note(n) for n in ch], 3.8, 1.2, 0.18), t)
    finish(b, 'ring_daybreak', loopfade=0.5)

def glasshouse():   # glass bells, slow arpeggios in A minor -> F -> C -> G
    b = np.zeros(int(16 * SR)); t = 0.0
    for ch in [[69, 72, 76, 81], [65, 69, 72, 77], [60, 64, 67, 72], [67, 71, 74, 79]]:
        for i, n in enumerate(ch + [ch[2]]): place(b, glass(note(n), vel=0.7 + 0.06 * (i % 2)), t + i * 0.42)
        t += 2.6 + 0.9
    finish(b, 'ring_glasshouse', loopfade=0.8)

def lantern():   # vibraphone lullaby phrase over a warm low note
    b = np.zeros(int(13 * SR))
    mel = [(0, 76), (0.5, 79), (1.0, 81), (2.0, 79), (2.5, 76), (3.0, 74), (4.0, 76),
           (6.0, 76), (6.5, 79), (7.0, 84), (8.0, 83), (8.5, 81), (9.0, 79), (10.0, 76)]
    for t, n in mel: place(b, vibes(note(n), vel=0.85), t)
    for t, n in [(0, 52), (3.0, 50), (6.0, 48), (9.0, 47)]: place(b, vibes(note(n), 3.2, 0.5), t)
    finish(b, 'ring_lantern', loopfade=0.6)

def paperboats():   # marimba, light syncopation
    b = np.zeros(int(9 * SR))
    pat = [(0, 72), (0.25, 79), (0.5, 76), (0.875, 79), (1.25, 74), (1.5, 79), (1.75, 76), (2.25, 72),
           (3.0, 72), (3.25, 79), (3.5, 76), (3.875, 81), (4.25, 79), (4.5, 76), (4.75, 74), (5.25, 72)]
    for t, n in pat: place(b, marimba(note(n), vel=0.85), t)
    for t, n in [(0, 48), (1.5, 55), (3.0, 45), (4.5, 52), (6.0, 48)]: place(b, marimba(note(n), 1.8, 0.55), t)
    finish(b, 'ring_paperboats', loopfade=0.4)

def moss():   # warm keys, lo-fi chords
    b = np.zeros(int(12 * SR))
    prog = [[57, 60, 64, 67], [53, 57, 60, 64], [55, 59, 62, 65], [52, 55, 59, 62]]   # Am7 Fmaj7 G7 Em7
    for i, ch in enumerate(prog):
        for k, n in enumerate(ch): place(b, keys(note(n), 2.8, 0.42), i * 2.8 + k * 0.03)
        place(b, keys(note(ch[-1] + 12), 1.4, 0.35), i * 2.8 + 1.4)
    finish(b, 'ring_moss', loopfade=0.6)

# ---------------- Notification and message sounds ----------------
def short_tones():
    s = lambda d: np.zeros(int(d * SR))
    b = s(1.2); place(b, droplet(note(84)), 0); place(b, glass(note(91), 1.0, 0.25), 0.05); finish(b, 'note_droplet')
    b = s(0.8); place(b, wood(note(76)), 0); place(b, wood(note(81)), 0.11); finish(b, 'note_pebble')
    b = s(2.0); [place(b, kalimba(note(n), 1.6, 0.9), i * 0.09) for i, n in enumerate([72, 76, 79])]; finish(b, 'note_bloom')
    b = s(2.5); place(b, glass(note(84), 2.2, 0.7), 0); place(b, glass(note(79), 2.2, 0.55), 0.16); finish(b, 'note_feather')
    b = s(1.8); place(b, marimba(note(79)), 0); place(b, marimba(note(74)), 0.14); finish(b, 'note_petal')
    b = s(2.2); place(b, glass(note(88), 2.0, 0.8), 0); finish(b, 'note_glint')
    b = s(0.7); place(b, wood(note(69), 0.2, 0.9), 0); place(b, wood(note(69), 0.2, 0.75), 0.16); finish(b, 'note_knock')
    b = s(2.6); [place(b, vibes(note(n), 2.2, 0.75), i * 0.05) for i, n in enumerate([72, 76, 79, 83])]; finish(b, 'note_firefly')
    b = s(1.6); place(b, kalimba(note(81), 1.4, 0.9), 0); place(b, kalimba(note(88), 1.2, 0.6), 0.07); finish(b, 'note_sprout')
    b = s(1.4); place(b, keys(note(76), 1.3, 0.8), 0); place(b, keys(note(83), 1.2, 0.6), 0.12); finish(b, 'note_cocoa')

# ---------------- Alarms: start almost silent and swell over about 30 seconds ----------------
def alarm(name, voice, notes, chords, step, dur=36.0):
    b = np.zeros(int(dur * SR)); t = 0.0; i = 0
    while t < dur - 3:
        g = 0.12 + 0.88 * min(1.0, t / 28.0) ** 1.5   # gentle crescendo
        place(b, voice(note(notes[i % len(notes)]), vel=g), t); t += step; i += 1
    for k, ch in enumerate(chords * 10):
        at = k * len(notes) * step / 2
        if at > dur - 4: break
        place(b, pad([note(n) for n in ch], len(notes) * step / 2 + 1.5, 2.0, 0.12 + 0.18 * min(1, at / 28)), at)
    finish(b, name, peak=0.8, loopfade=1.0)

short_tones()
daybreak(); glasshouse(); lantern(); paperboats(); moss()
alarm('alarm_sunrise', kalimba, [72, 76, 79, 84, 79, 76, 74, 79], [[48, 55, 64], [45, 52, 60]], 0.36)
alarm('alarm_tide', marimba, [67, 72, 74, 76, 79, 76, 74, 72], [[43, 50, 59], [48, 55, 64]], 0.3)
alarm('alarm_meadow', glass, [76, 79, 81, 84, 81, 79], [[52, 59, 64], [48, 55, 64]], 0.55)

# ---------------- Keypad: one soft tap per key, a pentatonic step apart ----------------
scale = [72, 74, 76, 79, 81, 84, 86, 88, 91, 93, 96, 98]   # 1..9, *, 0, #
for i, key in enumerate(['1', '2', '3', '4', '5', '6', '7', '8', '9', 'star', '0', 'hash']):
    b = np.zeros(int(0.35 * SR)); place(b, kalimba(note(scale[i] - 12), 0.3, 0.8), 0); place(b, wood(note(scale[i]), 0.1, 0.25), 0)
    finish(b, f'key_{key}', peak=0.5, tail=False)
