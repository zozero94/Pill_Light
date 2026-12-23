#!/usr/bin/env python3
"""Deterministic builder for 약신호등 (Drug Blinker) horizontal splash Lottie v5 JSON.

Choreography (150 frames @ 60fps = 2.5s):
  Beat 1 (0-25):   Single horizontal capsule pops in with subtle overshoot.
  Beat 2 (25-74):  Playful double bounce with squash-and-stretch, leveling to 0 deg.
  Beat 3 (74-106): Capsule uncaps left & right; horizontal traffic light springs out.
  Beat 4 (88-150): Left-to-right Red -> Yellow -> Green signal cascade + green halo ring.

Compatible with Compottie 2.x (Kotlin Multiplatform) and lottie-web 5.x.
"""

import json
from pathlib import Path

OUT_DIR = Path(__file__).resolve().parent
JSON_PATH = OUT_DIR / "yak_signal_splash.json"
HTML_PATH = OUT_DIR / "preview.html"

R = 44.0
K = round(R * 0.55228475, 4)  # 24.3005 exact quarter-circle Bezier handle


def hex_rgba(hex_color: str, alpha: float = 1.0) -> list[float]:
    h = hex_color.lstrip("#")
    return [
        round(int(h[0:2], 16) / 255.0, 4),
        round(int(h[2:4], 16) / 255.0, 4),
        round(int(h[4:6], 16) / 255.0, 4),
        alpha,
    ]


def static_prop(val):
    return {"a": 0, "k": val}


def anim_1d(keyframes: list[tuple]) -> dict:
    """keyframes: list of (frame, value, ease_out_xy, ease_in_xy) or (frame, value) for last."""
    k = []
    for idx, kf in enumerate(keyframes):
        t, val = kf[0], kf[1]
        if idx == len(keyframes) - 1:
            k.append({"t": t, "s": [val]})
        else:
            ox, oy = kf[2] if len(kf) > 2 else (0.33, 0.0)
            ix, iy = kf[3] if len(kf) > 3 else (0.67, 1.0)
            k.append(
                {
                    "t": t,
                    "s": [val],
                    "o": {"x": [ox], "y": [oy]},
                    "i": {"x": [ix], "y": [iy]},
                }
            )
    return {"a": 1, "k": k}


def anim_3d(keyframes: list[tuple]) -> dict:
    """keyframes: list of (frame, [x, y, z], ease_out_xy, ease_in_xy) or (frame, [x, y, z]) for last."""
    k = []
    for idx, kf in enumerate(keyframes):
        t, val = kf[0], kf[1]
        if idx == len(keyframes) - 1:
            k.append({"t": t, "s": val})
        else:
            ox, oy = kf[2] if len(kf) > 2 else (0.33, 0.0)
            ix, iy = kf[3] if len(kf) > 3 else (0.67, 1.0)
            k.append(
                {
                    "t": t,
                    "s": val,
                    "o": {"x": [ox, ox, ox], "y": [oy, oy, oy]},
                    "i": {"x": [ix, ix, ix], "y": [iy, iy, iy]},
                }
            )
    return {"a": 1, "k": k}


def shape_transform(p=(0, 0), a=(0, 0), s=(100, 100), r=0, o=100) -> dict:
    return {
        "ty": "tr",
        "p": static_prop(list(p)),
        "a": static_prop(list(a)),
        "s": static_prop(list(s)),
        "r": static_prop(r),
        "o": static_prop(o),
        "sk": static_prop(0),
        "sa": static_prop(0),
        "nm": "Transform",
    }


def fill_item(hex_color: str, opacity: float = 100, name: str = "Fill") -> dict:
    return {
        "ty": "fl",
        "c": static_prop(hex_rgba(hex_color)),
        "o": static_prop(opacity),
        "r": 1,
        "bm": 0,
        "nm": name,
    }


def stroke_item(
    hex_color: str, width: float, opacity: float = 100, name: str = "Stroke"
) -> dict:
    return {
        "ty": "st",
        "c": static_prop(hex_rgba(hex_color)),
        "o": static_prop(opacity),
        "w": static_prop(width),
        "lc": 2,
        "lj": 2,
        "ml": 4,
        "bm": 0,
        "nm": name,
    }


def rect_item(
    w: float, h: float, radius: float = 0, pos=(0, 0), name: str = "Rect"
) -> dict:
    return {
        "ty": "rc",
        "d": 1,
        "s": static_prop([w, h]),
        "p": static_prop(list(pos)),
        "r": static_prop(radius),
        "nm": name,
    }


def ellipse_item(w: float, h: float, pos=(0, 0), name: str = "Ellipse") -> dict:
    return {
        "ty": "el",
        "d": 1,
        "s": static_prop([w, h]),
        "p": static_prop(list(pos)),
        "nm": name,
    }


def path_item(
    vertices: list, in_tangents: list, out_tangents: list, name: str = "Path"
) -> dict:
    return {
        "ty": "sh",
        "ind": 0,
        "ks": static_prop(
            {
                "c": True,
                "v": vertices,
                "i": in_tangents,
                "o": out_tangents,
            }
        ),
        "nm": name,
    }


def group(name: str, items: list, p=(0, 0), s=(100, 100), o=100) -> dict:
    return {
        "ty": "gr",
        "nm": name,
        "it": [*items, shape_transform(p=p, s=s, o=o)],
    }


def make_ks(
    p=None,
    a=None,
    s=None,
    r=None,
    o=None,
) -> dict:
    return {
        "o": o if o is not None else static_prop(100),
        "r": r if r is not None else static_prop(0),
        "p": p if p is not None else static_prop([250, 250, 0]),
        "a": a if a is not None else static_prop([0, 0, 0]),
        "s": s if s is not None else static_prop([100, 100, 100]),
    }


def shape_layer(ind: int, name: str, ks: dict, shapes: list, parent: int | None = None) -> dict:
    layer = {
        "ddd": 0,
        "ind": ind,
        "ty": 4,
        "nm": name,
        "sr": 1,
        "ks": ks,
        "ao": 0,
        "shapes": shapes,
        "ip": 0,
        "op": 150,
        "st": 0,
        "bm": 0,
    }
    if parent is not None:
        layer["parent"] = parent
    return layer


def null_layer(ind: int, name: str, ks: dict) -> dict:
    return {
        "ddd": 0,
        "ind": ind,
        "ty": 3,
        "nm": name,
        "sr": 1,
        "ks": ks,
        "ao": 0,
        "ip": 0,
        "op": 150,
        "st": 0,
        "bm": 0,
    }


def build_animation() -> dict:
    # Easing presets
    EASE_OUT = ((0.16, 1.0), (0.30, 1.0))
    EASE_IN_OUT = ((0.42, 0.0), (0.58, 1.0))
    EASE_UP = ((0.18, 0.88), (0.32, 1.0))
    EASE_DOWN = ((0.65, 0.0), (0.85, 0.35))
    LINEAR = ((0.33, 0.33), (0.67, 0.67))

    # --- Geometry: Left Half-Capsule (Green) ---
    left_v = [[48.8, -44], [48.8, 44], [-4, 44], [-48, 0], [-4, -44]]
    left_i = [[0, 0], [0, 0], [0, 0], [0, K], [-K, 0]]
    left_o = [[0, 0], [0, 0], [-K, 0], [0, -K], [0, 0]]

    # --- Geometry: Right Half-Capsule (White) ---
    right_v = [[-48.8, -44], [4, -44], [48, 0], [4, 44], [-48.8, 44]]
    right_i = [[0, 0], [0, 0], [0, -K], [K, 0], [0, 0]]
    right_o = [[0, 0], [K, 0], [0, K], [0, 0], [0, 0]]

    # Layer 1 (ind=12): RightCap (White half, front-most)
    right_cap = shape_layer(
        ind=12,
        name="RightCap",
        parent=10,
        ks=make_ks(
            p=anim_3d(
                [
                    (0, [48, 0, 0], *LINEAR),
                    (74, [48, 0, 0], *EASE_OUT),
                    (104, [182, 0, 0]),
                ]
            ),
            s=anim_3d(
                [
                    (0, [100, 100, 100], *LINEAR),
                    (74, [100, 100, 100], *EASE_IN_OUT),
                    (104, [72, 72, 100]),
                ]
            ),
            r=anim_1d(
                [
                    (0, 0, *LINEAR),
                    (74, 0, *EASE_OUT),
                    (104, 8),
                ]
            ),
            o=anim_1d(
                [
                    (0, 100, *LINEAR),
                    (86, 100, *EASE_IN_OUT),
                    (102, 0),
                ]
            ),
        ),
        shapes=[
            # Delicate center seam line
            group(
                "RightSeam",
                [
                    rect_item(2, 86, radius=1, pos=(-48, 0), name="SeamRect"),
                    fill_item("#111827", opacity=8, name="SeamFill"),
                ],
            ),
            # White capsule body + crisp subtle border
            group(
                "RightHalfBody",
                [
                    path_item(right_v, right_i, right_o, name="RightHalfPath"),
                    fill_item("#FFFFFF", opacity=100, name="RightFill"),
                    stroke_item("#CBD5E1", width=1.5, opacity=100, name="RightStroke"),
                ],
            ),
        ],
    )

    # Layer 2 (ind=11): LeftCap (Safe Green half)
    left_cap = shape_layer(
        ind=11,
        name="LeftCap",
        parent=10,
        ks=make_ks(
            p=anim_3d(
                [
                    (0, [-48, 0, 0], *LINEAR),
                    (74, [-48, 0, 0], *EASE_OUT),
                    (104, [-182, 0, 0]),
                ]
            ),
            s=anim_3d(
                [
                    (0, [100, 100, 100], *LINEAR),
                    (74, [100, 100, 100], *EASE_IN_OUT),
                    (104, [72, 72, 100]),
                ]
            ),
            r=anim_1d(
                [
                    (0, 0, *LINEAR),
                    (74, 0, *EASE_OUT),
                    (104, -8),
                ]
            ),
            o=anim_1d(
                [
                    (0, 100, *LINEAR),
                    (86, 100, *EASE_IN_OUT),
                    (102, 0),
                ]
            ),
        ),
        shapes=[
            # Crisp white specular highlight pill
            group(
                "LeftGloss",
                [
                    rect_item(46, 9, radius=4.5, pos=(-4, -22), name="LeftGlossRect"),
                    fill_item("#FFFFFF", opacity=34, name="LeftGlossFill"),
                ],
            ),
            # Green capsule body + matching 1.5px stroke for exact height parity
            group(
                "LeftHalfBody",
                [
                    path_item(left_v, left_i, left_o, name="LeftHalfPath"),
                    fill_item("#16A34A", opacity=100, name="LeftFill"),
                    stroke_item("#15803D", width=1.5, opacity=100, name="LeftStroke"),
                ],
            ),
        ],
    )

    # Layer 3 (ind=10): CapsuleRig (null parent controlling Beat 1 pop-in & Beat 2 double bounce)
    capsule_rig = null_layer(
        ind=10,
        name="CapsuleRig",
        ks=make_ks(
            p=anim_3d(
                [
                    (0, [250, 250, 0], *LINEAR),
                    (25, [250, 250, 0], *EASE_IN_OUT),
                    (31, [250, 257, 0], *EASE_UP),
                    (43, [250, 206, 0], *EASE_DOWN),
                    (54, [250, 256, 0], *EASE_UP),
                    (64, [250, 224, 0], *EASE_DOWN),
                    (74, [250, 252, 0], *EASE_OUT),
                    (80, [250, 250, 0]),
                ]
            ),
            s=anim_3d(
                [
                    (0, [0, 0, 100], *EASE_OUT),
                    (16, [110, 110, 100], *EASE_IN_OUT),
                    (25, [100, 100, 100], *EASE_IN_OUT),
                    (31, [108, 90, 100], *EASE_UP),
                    (43, [94, 107, 100], *EASE_DOWN),
                    (54, [107, 91, 100], *EASE_UP),
                    (64, [96, 104, 100], *EASE_DOWN),
                    (74, [93, 106, 100], *EASE_OUT),
                    (80, [100, 100, 100]),
                ]
            ),
            r=anim_1d(
                [
                    (0, -6, *LINEAR),
                    (31, -6, *EASE_IN_OUT),
                    (43, 3, *EASE_IN_OUT),
                    (64, 0, *LINEAR),
                    (74, 0),
                ]
            ),
        ),
    )

    # Layer 4 (ind=23): GreenLampLit (Right lamp at [+66, 0], parented to TrafficLight)
    green_lamp = shape_layer(
        ind=23,
        name="GreenLampLit",
        parent=20,
        ks=make_ks(
            p=static_prop([66, 0, 0]),
            s=anim_3d(
                [
                    (0, [85, 85, 100], *LINEAR),
                    (108, [85, 85, 100], *EASE_OUT),
                    (117, [112, 112, 100], *EASE_IN_OUT),
                    (126, [100, 100, 100]),
                ]
            ),
            o=anim_1d(
                [
                    (0, 0, *LINEAR),
                    (108, 0, *EASE_OUT),
                    (114, 100),
                ]
            ),
        ),
        shapes=[
            group(
                "GreenSpec",
                [
                    ellipse_item(11, 11, pos=(-10, -10), name="SpecEl"),
                    fill_item("#FFFFFF", opacity=58, name="SpecFill"),
                ],
            ),
            group(
                "GreenCore",
                [
                    ellipse_item(36, 36, name="CoreEl"),
                    fill_item("#22C55E", opacity=100, name="CoreFill"),
                ],
            ),
            group(
                "GreenOuter",
                [
                    ellipse_item(48, 48, name="OuterEl"),
                    fill_item("#16A34A", opacity=100, name="OuterFill"),
                ],
            ),
        ],
    )

    # Layer 5 (ind=22): YellowLampLit (Center lamp at [0, 0], parented to TrafficLight)
    yellow_lamp = shape_layer(
        ind=22,
        name="YellowLampLit",
        parent=20,
        ks=make_ks(
            p=static_prop([0, 0, 0]),
            o=anim_1d(
                [
                    (0, 0, *LINEAR),
                    (98, 0, *EASE_OUT),
                    (103, 100, *LINEAR),
                    (108, 100, *EASE_IN_OUT),
                    (114, 0),
                ]
            ),
        ),
        shapes=[
            group(
                "YellowSpec",
                [
                    ellipse_item(11, 11, pos=(-10, -10), name="SpecEl"),
                    fill_item("#FFFFFF", opacity=48, name="SpecFill"),
                ],
            ),
            group(
                "YellowGlow",
                [
                    ellipse_item(48, 48, name="GlowEl"),
                    fill_item("#FACC15", opacity=100, name="GlowFill"),
                ],
            ),
        ],
    )

    # Layer 6 (ind=21): RedLampLit (Left lamp at [-66, 0], parented to TrafficLight)
    red_lamp = shape_layer(
        ind=21,
        name="RedLampLit",
        parent=20,
        ks=make_ks(
            p=static_prop([-66, 0, 0]),
            o=anim_1d(
                [
                    (0, 0, *LINEAR),
                    (88, 0, *EASE_OUT),
                    (93, 100, *LINEAR),
                    (98, 100, *EASE_IN_OUT),
                    (104, 0),
                ]
            ),
        ),
        shapes=[
            group(
                "RedSpec",
                [
                    ellipse_item(11, 11, pos=(-10, -10), name="SpecEl"),
                    fill_item("#FFFFFF", opacity=38, name="SpecFill"),
                ],
            ),
            group(
                "RedGlow",
                [
                    ellipse_item(48, 48, name="GlowEl"),
                    fill_item("#EF4444", opacity=100, name="GlowFill"),
                ],
            ),
        ],
    )

    # Layer 7 (ind=20): TrafficLight (Horizontal stadium housing + 3 neutral dark lamp wells)
    traffic_light = shape_layer(
        ind=20,
        name="TrafficLight",
        ks=make_ks(
            p=static_prop([250, 250, 0]),
            s=anim_3d(
                [
                    (0, [38, 72, 100], *LINEAR),
                    (75, [38, 72, 100], *EASE_OUT),
                    (93, [107, 105, 100], *EASE_IN_OUT),
                    (101, [98, 99, 100], *EASE_IN_OUT),
                    (109, [100, 100, 100]),
                ]
            ),
            o=anim_1d(
                [
                    (0, 0, *LINEAR),
                    (75, 0, *EASE_OUT),
                    (81, 100),
                ]
            ),
        ),
        shapes=[
            # 3 unlit sockets (clean neutral slate #28303D)
            group(
                "Sockets",
                [
                    ellipse_item(48, 48, pos=(-66, 0), name="RedSocket"),
                    ellipse_item(48, 48, pos=(0, 0), name="YellowSocket"),
                    ellipse_item(48, 48, pos=(66, 0), name="GreenSocket"),
                    fill_item("#28303D", opacity=100, name="SocketFill"),
                ],
            ),
            # Main deep charcoal horizontal stadium body + subtle inner bezel
            group(
                "HousingBody",
                [
                    rect_item(244, 104, radius=52, pos=(0, 0), name="BodyRect"),
                    fill_item("#191F28", opacity=100, name="BodyFill"),
                    stroke_item("#2B3442", width=2, opacity=100, name="BodyBezel"),
                ],
            ),
            # Soft drop elevation behind housing
            group(
                "HousingElevation",
                [
                    rect_item(244, 104, radius=52, pos=(0, 6), name="ElevRect"),
                    fill_item("#111827", opacity=10, name="ElevFill"),
                ],
            ),
        ],
    )

    # Layer 8 (ind=30): GreenHaloRing (centered on Right Green Lamp world coords [316, 250])
    green_halo = shape_layer(
        ind=30,
        name="GreenHaloRing",
        ks=make_ks(
            p=static_prop([316, 250, 0]),
            s=anim_3d(
                [
                    (0, [72, 72, 100], *LINEAR),
                    (110, [72, 72, 100], *EASE_OUT),
                    (144, [165, 165, 100]),
                ]
            ),
            o=anim_1d(
                [
                    (0, 0, *LINEAR),
                    (110, 0, *EASE_OUT),
                    (116, 48, *EASE_IN_OUT),
                    (144, 0),
                ]
            ),
        ),
        shapes=[
            group(
                "HaloCircle",
                [
                    ellipse_item(96, 96, name="HaloEl"),
                    stroke_item("#22C55E", width=6, opacity=100, name="HaloStroke"),
                ],
            )
        ],
    )

    # Layer 9 (ind=40): GroundShadow (horizontal ambient shadow beneath capsule/traffic light)
    ground_shadow = shape_layer(
        ind=40,
        name="GroundShadow",
        ks=make_ks(
            p=static_prop([250, 336, 0]),
            s=anim_3d(
                [
                    (0, [10, 10, 100], *EASE_OUT),
                    (16, [104, 100, 100], *EASE_IN_OUT),
                    (25, [95, 95, 100], *EASE_IN_OUT),
                    (31, [104, 100, 100], *EASE_UP),
                    (43, [64, 64, 100], *EASE_DOWN),
                    (54, [102, 98, 100], *EASE_UP),
                    (64, [76, 76, 100], *EASE_DOWN),
                    (74, [96, 96, 100], *EASE_OUT),
                    (104, [115, 100, 100]),
                ]
            ),
            o=static_prop(100),
        ),
        shapes=[
            group(
                "ShadowEllipse",
                [
                    ellipse_item(190, 18, name="ShadowEl"),
                    fill_item("#111827", opacity=8, name="ShadowFill"),
                ],
            )
        ],
    )

    # Layer 10 (ind=50): Clean soft off-white background
    background = shape_layer(
        ind=50,
        name="Background",
        ks=make_ks(p=static_prop([250, 250, 0])),
        shapes=[
            group(
                "BgRect",
                [
                    rect_item(500, 500, radius=0, name="Bg"),
                    fill_item("#F7FAF8", opacity=100, name="BgFill"),
                ],
            )
        ],
    )

    return {
        "v": "5.9.0",
        "fr": 60,
        "ip": 0,
        "op": 150,
        "w": 500,
        "h": 500,
        "nm": "YakSignalSplash",
        "ddd": 0,
        "assets": [],
        "layers": [
            right_cap,
            left_cap,
            capsule_rig,
            green_lamp,
            yellow_lamp,
            red_lamp,
            traffic_light,
            green_halo,
            ground_shadow,
            background,
        ],
    }


def build_preview_html(animation_data: dict) -> str:
    embedded = json.dumps(animation_data, separators=(",", ":"))
    return f"""<!DOCTYPE html>
<html lang="ko">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>약신호등 스플래시 Lottie 미리보기</title>
  <script src="https://cdnjs.cloudflare.com/ajax/libs/lottie-web/5.12.2/lottie.min.js"></script>
  <style>
    * {{ box-sizing: border-box; margin: 0; padding: 0; }}
    body {{
      font-family: -apple-system, BlinkMacSystemFont, "Pretendard", "Noto Sans KR", sans-serif;
      background: #F7FAF8;
      color: #111827;
      min-height: 100vh;
      display: flex;
      align-items: center;
      justify-content: center;
    }}
    body.capture-mode {{
      overflow: hidden;
    }}
    .card {{
      background: #FFFFFF;
      border: 1px solid #E5E7EB;
      border-radius: 24px;
      padding: 24px;
      box-shadow: 0 12px 32px rgba(17, 24, 39, 0.06);
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 16px;
    }}
    body.capture-mode .card {{
      background: transparent;
      border: none;
      border-radius: 0;
      padding: 0;
      box-shadow: none;
      gap: 0;
    }}
    #lottie-stage {{
      width: 500px;
      height: 500px;
      border-radius: 16px;
      overflow: hidden;
      background: #F7FAF8;
    }}
    body.capture-mode #lottie-stage {{
      border-radius: 0;
    }}
    .controls {{
      width: 100%;
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 12px;
    }}
    body.capture-mode .controls {{
      display: none;
    }}
    button {{
      border: none;
      border-radius: 12px;
      padding: 10px 16px;
      font-size: 14px;
      font-weight: 600;
      cursor: pointer;
    }}
    .btn-primary {{
      background: #16A34A;
      color: #FFFFFF;
    }}
    .btn-secondary {{
      background: #F3F4F6;
      color: #1F2937;
    }}
    input[type="range"] {{
      flex: 1;
      accent-color: #16A34A;
    }}
    .frame-label {{
      font-size: 13px;
      color: #6B7280;
      min-width: 72px;
      text-align: right;
      font-variant-numeric: tabular-nums;
    }}
  </style>
</head>
<body>
  <div class="card">
    <div id="lottie-stage"></div>
    <div class="controls">
      <button class="btn-primary" id="replayBtn">다시 재생</button>
      <button class="btn-secondary" id="speedBtn">0.5x</button>
      <input type="range" id="scrubber" min="0" max="149" value="0" />
      <span class="frame-label" id="frameLabel">0 / 150</span>
    </div>
  </div>
  <script>
    const animationData = {embedded};
    const params = new URLSearchParams(window.location.search);
    const captureFrame = params.get("frame");
    const isCapture = captureFrame !== null;
    if (isCapture) {{
      document.body.classList.add("capture-mode");
    }}

    const anim = lottie.loadAnimation({{
      container: document.getElementById("lottie-stage"),
      renderer: "svg",
      loop: false,
      autoplay: !isCapture,
      animationData: animationData
    }});

    const scrubber = document.getElementById("scrubber");
    const frameLabel = document.getElementById("frameLabel");
    const replayBtn = document.getElementById("replayBtn");
    const speedBtn = document.getElementById("speedBtn");
    let slow = false;

    if (isCapture) {{
      anim.addEventListener("DOMLoaded", () => {{
        anim.goToAndStop(Number(captureFrame), true);
        document.title = "READY";
      }});
      anim.goToAndStop(Number(captureFrame), true);
      document.title = "READY";
    }} else {{
      anim.addEventListener("enterFrame", (e) => {{
        const f = Math.round(e.currentTime);
        scrubber.value = f;
        frameLabel.textContent = `${{f}} / 150`;
      }});
      replayBtn.addEventListener("click", () => {{
        anim.goToAndPlay(0, true);
      }});
      speedBtn.addEventListener("click", () => {{
        slow = !slow;
        anim.setSpeed(slow ? 0.5 : 1.0);
        speedBtn.textContent = slow ? "1.0x" : "0.5x";
      }});
      scrubber.addEventListener("input", () => {{
        const f = Number(scrubber.value);
        anim.goToAndStop(f, true);
        frameLabel.textContent = `${{f}} / 150`;
      }});
    }}
  </script>
</body>
</html>
"""


def main() -> None:
    data = build_animation()
    JSON_PATH.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    HTML_PATH.write_text(build_preview_html(data), encoding="utf-8")
    print(f"Wrote {JSON_PATH} ({JSON_PATH.stat().st_size} bytes)")
    print(f"Wrote {HTML_PATH} ({HTML_PATH.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
