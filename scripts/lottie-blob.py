#!/usr/bin/env python3
"""Writes src/main/res/raw/mascot_blob.json: the mascot blob as a Lottie animation, for the
renderer bakeoff. Frames 0-120 loop a calm breath (Content); 120-140 collapse into a puddle; 140-240
loop gasping pulses with a gulping mouth. The point is runtime cost against the Canvas mascot, so
the body is a 12-point bezier path with comparable complexity, not a copy of its art.

    python3 scripts/lottie-blob.py
"""
import json
import math
import os

R = 150.0
POINTS = 12


def body(width, height, spread):
    """Closed bezier path for the blob, foot at the origin, as Lottie vertex lists."""
    vs = []
    for i in range(POINTS):
        a = 2 * math.pi * i / POINTS
        u, v = math.cos(a), math.sin(a)
        e = 2 / 2.3 if v < 0 else 2 / 5
        up = 0.5 - 0.5 * math.copysign(abs(v) ** e, v)
        x = width * math.copysign(abs(u) ** e, u) * (1 + spread * (1 - up) ** 2)
        vs.append([round(x * R, 2), round(-up * height * R, 2)])
    ins, outs = [], []
    for i in range(POINTS):
        p, n = vs[i - 1], vs[(i + 1) % POINTS]
        d = [(n[0] - p[0]) / 6, (n[1] - p[1]) / 6]
        ins.append([round(-d[0], 2), round(-d[1], 2)])
        outs.append([round(d[0], 2), round(d[1], 2)])
    return {"i": ins, "o": outs, "v": vs, "c": True}


# (frame, width, height, spread, eye size, mouth open)
CONTENT = (1.0, 1.9, 0.04)
CONTENT_IN = (0.975, 1.95, 0.04)
PUDDLE = (1.5, 0.95, 0.22)
PUDDLE_IN = (1.44, 1.03, 0.22)
KEYS = [(0, CONTENT, 0.0), (60, CONTENT_IN, 0.0), (120, CONTENT, 0.0), (140, PUDDLE, 1.0)]
frame, inhale = 140, True
while frame < 240:
    frame += 10
    KEYS.append((frame, PUDDLE_IN if inhale else PUDDLE, 0.3 if inhale else 1.0))
    inhale = not inhale

EASE = {"i": {"x": [0.45], "y": [1]}, "o": {"x": [0.55], "y": [0]}}


def animated(values):
    """An animated property from (frame, value) pairs."""
    keys = [dict({"t": t, "s": v}, **EASE) for t, v in values[:-1]]
    keys.append({"t": values[-1][0], "s": values[-1][1]})
    return {"a": 1, "k": keys}


def static(v):
    return {"a": 0, "k": v}


def transform():
    return {"ty": "tr", "p": static([0, 0]), "a": static([0, 0]), "s": static([100, 100]),
            "r": static(0), "o": static(100), "sk": static(0), "sa": static(0)}


def fill(rgb, name):
    return {"ty": "fl", "nm": name, "c": static(rgb + [1]), "o": static(100), "r": 1}


def face_y(shape):
    return -0.6 * shape[1] * R


def eye(side):
    return {"ty": "el", "nm": "Eye", "d": 1,
            "p": animated([(t, [side * 0.36 * R * (0.6 + 0.4 * s[0]), face_y(s) - 0.06 * R]) for t, s, _ in KEYS]),
            "s": animated([(t, [0.32 * R if m == 0 else 0.34 * R] * 2) for t, s, m in KEYS])}


mouth = {"ty": "el", "nm": "Mouth", "d": 1,
         "p": animated([(t, [0, face_y(s) + 0.3 * R]) for t, s, _ in KEYS]),
         "s": animated([(t, [(0.12 + 0.2 * m) * R, max(0.05, 0.4 * m) * R]) for t, s, m in KEYS])}

shapes = [
    {"ty": "gr", "nm": "Face", "it": [eye(-1), eye(1), mouth, fill([0, 0, 0], "Ink"), transform()]},
    {"ty": "gr", "nm": "Body", "it": [
        {"ty": "sh", "nm": "Outline", "ks": animated([(t, [body(*s)]) for t, s, _ in KEYS])},
        fill([0.298, 0.878, 0.541], "Fill"), transform()]},
]

layer = {"ddd": 0, "ind": 1, "ty": 4, "nm": "Mascot", "sr": 1, "ao": 0, "ip": 0, "op": 240, "st": 0, "bm": 0,
         "ks": {"o": static(100), "r": static(0), "p": static([500, 480, 0]), "a": static([0, 0, 0]),
                "s": static([100, 100, 100])},
         "shapes": shapes}

doc = {"v": "5.7.4", "fr": 30, "ip": 0, "op": 240, "w": 1000, "h": 600, "nm": "mascot_blob", "ddd": 0,
       "assets": [], "markers": [{"tm": 0, "cm": "idle", "dr": 120}, {"tm": 140, "cm": "gasping", "dr": 100}],
       "layers": [layer]}

out = os.path.join(os.path.dirname(__file__), "..", "src", "main", "res", "raw", "mascot_blob.json")
os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, "w") as f:
    json.dump(doc, f, separators=(",", ":"))
