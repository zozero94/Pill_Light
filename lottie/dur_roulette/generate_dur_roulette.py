#!/usr/bin/env python3
"""Generate DUR Traffic-Light Roulette Lottie JSONs (Compottie + lottie-web compatible)
and an interactive 390x844 mobile transition prototype (flow_preview.html).

Outputs in lottie/dur_roulette/:
  - dur_roulette_loop.json   (36f @ 60fps seamless rolling loop while waiting on API)
  - dur_roulette_safe.json   (110f @ 60fps rolling -> decelerating -> Green lock + halo)
  - dur_roulette_warn.json   (110f @ 60fps rolling -> decelerating -> Yellow lock + halo)
  - dur_roulette_danger.json (110f @ 60fps rolling -> decelerating -> Red lock + halo)
  - flow_preview.html        (390x844 mobile frame demonstrating roulette -> glide up ->
                              first-dose highlight pulse + smart meal-proximity tooltip +
                              1-tap first-dose slot chips)
"""

import json
from pathlib import Path

OUT_DIR = Path(__file__).resolve().parent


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


def stroke_item(hex_color: str, width: float, opacity: float = 100, name: str = "Stroke") -> dict:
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


def rect_item(w: float, h: float, radius: float = 0, pos=(0, 0), name: str = "Rect") -> dict:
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


def group(name: str, items: list, p=(0, 0), s=(100, 100), o=100) -> dict:
    return {"ty": "gr", "nm": name, "it": [*items, shape_transform(p=p, s=s, o=o)]}


def make_ks(p=None, a=None, s=None, r=None, o=None) -> dict:
    return {
        "o": o if o is not None else static_prop(100),
        "r": r if r is not None else static_prop(0),
        "p": p if p is not None else static_prop([240, 110, 0]),
        "a": a if a is not None else static_prop([0, 0, 0]),
        "s": s if s is not None else static_prop([100, 100, 100]),
    }


def shape_layer(ind: int, name: str, ks: dict, shapes: list, op: int, parent: int | None = None) -> dict:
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
        "op": op,
        "st": 0,
        "bm": 0,
    }
    if parent is not None:
        layer["parent"] = parent
    return layer


def build_opacity_track(pulses: list[tuple[int, int, int]], hold_from: int | None, op: int) -> dict:
    """Build smooth opacity keyframes from (start_f, peak_f, end_f) pulses, optional lock hold."""
    LINEAR = ((0.33, 0.33), (0.67, 0.67))
    EASE_OUT = ((0.16, 1.0), (0.30, 1.0))
    pts: list[tuple] = []
    cur_t = -1

    def add(t: int, v: int, ease=LINEAR):
        nonlocal cur_t
        if t <= cur_t:
            t = cur_t + 1
        pts.append((t, v, *ease))
        cur_t = t

    if not pulses or pulses[0][0] > 0:
        add(0, 0)

    for s, p, e in pulses:
        if s > cur_t:
            add(s, 0, EASE_OUT)
        add(p, 100, LINEAR)
        add(e, 0, LINEAR)

    if hold_from is not None:
        if hold_from > cur_t:
            add(hold_from, 0, EASE_OUT)
        add(hold_from + 5, 100, LINEAR)
        pts.append((op, 100))
    else:
        if cur_t < op:
            pts.append((op, 0))
        else:
            pts[-1] = (pts[-1][0], pts[-1][1])

    # Strip ease from final keyframe
    last = pts[-1]
    pts[-1] = (last[0], last[1])
    return anim_1d(pts)


def build_roulette(mode: str) -> dict:
    """mode: 'loop' | 'safe' | 'warn' | 'danger'"""
    EASE_OUT = ((0.16, 1.0), (0.30, 1.0))
    EASE_IN_OUT = ((0.42, 0.0), (0.58, 1.0))
    LINEAR = ((0.33, 0.33), (0.67, 0.67))

    w, h = 480, 220
    cx, cy = 240, 110

    if mode == "loop":
        op = 36
        # Seamless 36-frame rolling cycle (Red 0-12, Yellow 12-24, Green 24-36)
        red_o = build_opacity_track([(0, 4, 13)], None, op)
        yel_o = build_opacity_track([(11, 16, 25)], None, op)
        grn_o = build_opacity_track([(23, 28, 35)], None, op)
        housing_s = static_prop([100, 100, 100])
        lock_color = None
        lock_x = 0
        lock_f = 999
    else:
        op = 110
        # Decelerating roulette cadence:
        # Cycle 1 fast (step 5f): R(0..6), Y(5..11), G(10..16)
        # Cycle 2 fast (step 6f): R(15..22), Y(21..28), G(27..34)
        # Cycle 3 medium (step 8f): R(33..42), Y(41..50), G(49..58)
        # Final slow approach + lock around frame 70
        if mode == "safe":
            red_o = build_opacity_track([(0, 3, 7), (15, 18, 23), (33, 37, 43), (57, 61, 67)], None, op)
            yel_o = build_opacity_track([(5, 8, 12), (21, 24, 29), (41, 45, 51), (64, 68, 74)], None, op)
            grn_o = build_opacity_track([(10, 13, 17), (27, 30, 35), (49, 53, 59)], hold_from=72, op=op)
            lock_color, lock_x, lock_f = "#22C55E", 68, 72
        elif mode == "warn":
            red_o = build_opacity_track([(0, 3, 7), (15, 18, 23), (33, 37, 43), (58, 63, 70)], None, op)
            yel_o = build_opacity_track([(5, 8, 12), (21, 24, 29), (41, 45, 51)], hold_from=69, op=op)
            grn_o = build_opacity_track([(10, 13, 17), (27, 30, 35), (49, 53, 60)], None, op)
            lock_color, lock_x, lock_f = "#FACC15", 0, 69
        else:  # danger
            red_o = build_opacity_track([(0, 3, 7), (15, 18, 23), (33, 37, 43)], hold_from=68, op=op)
            yel_o = build_opacity_track([(5, 8, 12), (21, 24, 29), (41, 45, 52)], None, op)
            grn_o = build_opacity_track([(10, 13, 17), (27, 30, 35), (50, 56, 66)], None, op)
            lock_color, lock_x, lock_f = "#EF4444", -68, 68

        # Subtle tactile lock-in pop on housing when the roulette stops
        housing_s = anim_3d(
            [
                (0, [98, 98, 100], *EASE_IN_OUT),
                (lock_f, [98, 98, 100], *EASE_OUT),
                (lock_f + 7, [105, 105, 100], *EASE_IN_OUT),
                (lock_f + 16, [100, 100, 100]),
            ]
        )

    def lamp_scale(is_winner: bool):
        if not is_winner or mode == "loop":
            return static_prop([100, 100, 100])
        return anim_3d(
            [
                (0, [100, 100, 100], *LINEAR),
                (lock_f, [86, 86, 100], *EASE_OUT),
                (lock_f + 8, [112, 112, 100], *EASE_IN_OUT),
                (lock_f + 18, [100, 100, 100]),
            ]
        )

    green_lamp = shape_layer(
        ind=23,
        name="GreenLampLit",
        parent=20,
        op=op,
        ks=make_ks(p=static_prop([68, 0, 0]), s=lamp_scale(mode == "safe"), o=grn_o),
        shapes=[
            group("GreenSpec", [ellipse_item(11, 11, pos=(-10, -10)), fill_item("#FFFFFF", 58)]),
            group("GreenCore", [ellipse_item(36, 36), fill_item("#22C55E", 100)]),
            group("GreenOuter", [ellipse_item(50, 50), fill_item("#16A34A", 100)]),
        ],
    )

    yellow_lamp = shape_layer(
        ind=22,
        name="YellowLampLit",
        parent=20,
        op=op,
        ks=make_ks(p=static_prop([0, 0, 0]), s=lamp_scale(mode == "warn"), o=yel_o),
        shapes=[
            group("YellowSpec", [ellipse_item(11, 11, pos=(-10, -10)), fill_item("#FFFFFF", 48)]),
            group("YellowOuter", [ellipse_item(50, 50), fill_item("#FACC15", 100)]),
        ],
    )

    red_lamp = shape_layer(
        ind=21,
        name="RedLampLit",
        parent=20,
        op=op,
        ks=make_ks(p=static_prop([-68, 0, 0]), s=lamp_scale(mode == "danger"), o=red_o),
        shapes=[
            group("RedSpec", [ellipse_item(11, 11, pos=(-10, -10)), fill_item("#FFFFFF", 42)]),
            group("RedOuter", [ellipse_item(50, 50), fill_item("#EF4444", 100)]),
        ],
    )

    traffic_light = shape_layer(
        ind=20,
        name="TrafficLight",
        op=op,
        ks=make_ks(p=static_prop([cx, cy, 0]), s=housing_s),
        shapes=[
            group(
                "Sockets",
                [
                    ellipse_item(50, 50, pos=(-68, 0)),
                    ellipse_item(50, 50, pos=(0, 0)),
                    ellipse_item(50, 50, pos=(68, 0)),
                    fill_item("#28303D", 100),
                ],
            ),
            group(
                "HousingBody",
                [
                    rect_item(252, 108, radius=54),
                    fill_item("#191F28", 100),
                    stroke_item("#2B3442", 2, 100),
                ],
            ),
            group(
                "HousingShadow",
                [
                    rect_item(252, 108, radius=54, pos=(0, 7)),
                    fill_item("#111827", 10),
                ],
            ),
        ],
    )

    layers = [green_lamp, yellow_lamp, red_lamp, traffic_light]

    if lock_color is not None:
        halo = shape_layer(
            ind=30,
            name="ResultHaloRing",
            op=op,
            ks=make_ks(
                p=static_prop([cx + lock_x, cy, 0]),
                s=anim_3d(
                    [
                        (0, [70, 70, 100], *LINEAR),
                        (lock_f + 2, [70, 70, 100], *EASE_OUT),
                        (op - 4, [170, 170, 100]),
                    ]
                ),
                o=anim_1d(
                    [
                        (0, 0, *LINEAR),
                        (lock_f + 2, 0, *EASE_OUT),
                        (lock_f + 8, 52, *EASE_IN_OUT),
                        (op - 4, 0),
                    ]
                ),
            ),
            shapes=[
                group("HaloCircle", [ellipse_item(96, 96), stroke_item(lock_color, 6, 100)])
            ],
        )
        layers.append(halo)

    return {
        "v": "5.9.0",
        "fr": 60,
        "ip": 0,
        "op": op,
        "w": w,
        "h": h,
        "nm": f"DurRoulette_{mode}",
        "ddd": 0,
        "assets": [],
        "layers": layers,
    }


def build_flow_preview_html(safe_data: dict, warn_data: dict, danger_data: dict) -> str:
    safe_json = json.dumps(safe_data, separators=(",", ":"))
    warn_json = json.dumps(warn_data, separators=(",", ":"))
    danger_json = json.dumps(danger_data, separators=(",", ":"))

    return f"""<!DOCTYPE html>
<html lang="ko">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>약신호등 · 촬영 직후 룰렛 → 상단 전환 프로토타입 (390×844)</title>
  <script src="https://cdnjs.cloudflare.com/ajax/libs/lottie-web/5.12.2/lottie.min.js"></script>
  <style>
    * {{ box-sizing: border-box; margin: 0; padding: 0; }}
    body {{
      font-family: -apple-system, BlinkMacSystemFont, "Pretendard", "Noto Sans KR", sans-serif;
      background: #E9EEF0;
      color: #111827;
      min-height: 100vh;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      padding: 20px;
      gap: 16px;
    }}
    body.capture-mode {{
      background: #F7FAF8;
      padding: 0;
      gap: 0;
      overflow: hidden;
      align-items: flex-start;
      justify-content: flex-start;
    }}
    .sim-bar {{
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
      justify-content: center;
      max-width: 560px;
      background: #FFFFFF;
      padding: 12px 16px;
      border-radius: 16px;
      box-shadow: 0 4px 16px rgba(17,24,39,0.06);
    }}
    body.capture-mode .sim-bar {{ display: none; }}
    .sim-group {{
      display: flex;
      gap: 6px;
      align-items: center;
    }}
    .sim-label {{
      font-size: 12px;
      font-weight: 700;
      color: #6B7280;
      margin-right: 4px;
    }}
    .sim-btn {{
      border: 1px solid #E5E7EB;
      background: #F9FAFB;
      color: #1F2937;
      border-radius: 999px;
      padding: 6px 12px;
      font-size: 12px;
      font-weight: 600;
      cursor: pointer;
    }}
    .sim-btn.active {{
      background: #191F28;
      color: #FFFFFF;
      border-color: #191F28;
    }}

    /* Crisp 390x844 mobile device frame */
    .phone-frame {{
      width: 390px;
      height: 844px;
      background: #F7FAF8;
      border-radius: 40px;
      box-shadow: 0 24px 60px rgba(17, 24, 39, 0.16), 0 0 0 8px #191F28;
      position: relative;
      overflow: hidden;
      display: flex;
      flex-direction: column;
    }}
    body.capture-mode .phone-frame {{
      border-radius: 0;
      box-shadow: none;
    }}

    .top-bar {{
      height: 52px;
      padding: 0 20px;
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-shrink: 0;
      opacity: 0;
      transition: opacity 0.35s ease;
    }}
    .phone-frame.settled .top-bar {{ opacity: 1; }}
    .brand {{ font-size: 18px; font-weight: 800; letter-spacing: -0.02em; }}
    .top-action {{ font-size: 13px; font-weight: 600; color: #16A34A; }}

    /* Hero Lottie Stage: starts centered, glides smoothly to top slot */
    .hero-stage {{
      width: 100%;
      display: flex;
      flex-direction: column;
      align-items: center;
      padding-top: 6px;
      transform: translateY(220px) scale(1.12);
      transition: transform 0.65s cubic-bezier(0.22, 1, 0.36, 1);
      z-index: 10;
    }}
    .phone-frame.settled .hero-stage {{
      transform: translateY(0px) scale(1.0);
    }}
    #roulette-lottie {{
      width: 240px;
      height: 110px;
    }}
    .analyzing-caption {{
      margin-top: 16px;
      text-align: center;
      transition: opacity 0.25s ease;
    }}
    .phone-frame.settled .analyzing-caption {{
      opacity: 0;
      height: 0;
      margin-top: 0;
      overflow: hidden;
    }}
    .analyzing-title {{
      font-size: 19px;
      font-weight: 800;
      color: #111827;
      letter-spacing: -0.02em;
    }}
    .analyzing-sub {{
      margin-top: 6px;
      font-size: 13px;
      color: #6B7280;
    }}

    /* Result content fades & slides up after roulette locks */
    .result-body {{
      flex: 1;
      padding: 0 20px 20px;
      display: flex;
      flex-direction: column;
      gap: 12px;
      opacity: 0;
      transform: translateY(36px);
      transition: opacity 0.5s ease 0.15s, transform 0.55s cubic-bezier(0.22, 1, 0.36, 1) 0.15s;
      overflow-y: auto;
    }}
    .phone-frame.settled .result-body {{
      opacity: 1;
      transform: translateY(0);
    }}
    .result-head {{
      text-align: center;
      margin-bottom: 4px;
    }}
    .result-title {{
      font-size: 22px;
      font-weight: 800;
      letter-spacing: -0.02em;
      color: #111827;
    }}
    .result-sub {{
      margin-top: 4px;
      font-size: 13px;
      color: #4B5563;
    }}

    /* White Toss Card */
    .card {{
      background: #FFFFFF;
      border-radius: 20px;
      padding: 16px;
      border: 1px solid #E5E7EB;
    }}
    .card-header {{
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-bottom: 10px;
    }}
    .card-title {{
      font-size: 15px;
      font-weight: 700;
      color: #111827;
    }}
    .tiny-link {{
      font-size: 12px;
      color: #6B7280;
      font-weight: 500;
    }}

    /* Smart Meal-Time Proximity Tooltip */
    .tooltip-wrap {{
      position: relative;
      margin-bottom: 10px;
      opacity: 0;
      transform: translateY(8px) scale(0.96);
      transition: opacity 0.4s ease 0.55s, transform 0.45s cubic-bezier(0.22, 1, 0.36, 1) 0.55s;
    }}
    .phone-frame.settled .tooltip-wrap {{
      opacity: 1;
      transform: translateY(0) scale(1);
    }}
    .tooltip-bubble {{
      background: #191F28;
      color: #FFFFFF;
      font-size: 12.5px;
      font-weight: 600;
      padding: 9px 12px;
      border-radius: 12px;
      line-height: 1.4;
      position: relative;
    }}
    .tooltip-bubble::after {{
      content: "";
      position: absolute;
      bottom: -6px;
      left: var(--tip-left, 44px);
      width: 12px;
      height: 12px;
      background: #191F28;
      transform: rotate(45deg);
      border-radius: 2px;
      transition: left 0.25s ease;
    }}

    /* 1-Tap First-Dose Slot Chips + Highlight Pulse Animation */
    .chip-row {{
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 8px;
    }}
    .slot-chip {{
      border: 1.5px solid #E5E7EB;
      background: #F9FAFB;
      border-radius: 14px;
      padding: 11px 6px;
      text-align: center;
      cursor: pointer;
      transition: all 0.2s ease;
    }}
    .slot-chip .chip-main {{
      display: block;
      font-size: 13px;
      font-weight: 700;
      color: #374151;
    }}
    .slot-chip .chip-sub {{
      display: block;
      font-size: 11px;
      color: #6B7280;
      margin-top: 2px;
    }}
    .slot-chip.active {{
      border-color: #16A34A;
      background: #DCFCE7;
    }}
    .slot-chip.active .chip-main {{ color: #14532D; }}
    .slot-chip.active .chip-sub {{ color: #15803D; font-weight: 600; }}
    .phone-frame.settled .slot-chip.active.highlight-pulse {{
      animation: firstDosePulse 1.6s ease-out 0.45s 2;
    }}
    @keyframes firstDosePulse {{
      0% {{ box-shadow: 0 0 0 0 rgba(22, 163, 74, 0.45); }}
      70% {{ box-shadow: 0 0 0 10px rgba(22, 163, 74, 0); }}
      100% {{ box-shadow: 0 0 0 0 rgba(22, 163, 74, 0); }}
    }}

    .schedule-strip {{
      margin-top: 12px;
      background: #F7FAF8;
      border-radius: 12px;
      padding: 10px 12px;
      display: flex;
      justify-content: space-between;
      align-items: center;
      font-size: 12px;
      color: #374151;
      font-weight: 600;
    }}
    .schedule-strip strong {{ color: #16A34A; }}

    .drug-row {{
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
    }}
    .drug-name {{ font-size: 15px; font-weight: 700; color: #111827; }}
    .drug-desc {{ font-size: 12.5px; color: #4B5563; margin-top: 2px; }}
    .warn-tag {{
      background: #FEF9C3;
      color: #1F2937;
      font-size: 11px;
      font-weight: 700;
      padding: 4px 8px;
      border-radius: 999px;
      white-space: nowrap;
    }}
    .danger-banner {{
      background: #FEE2E2;
      color: #991B1B;
      border-radius: 14px;
      padding: 12px;
      font-size: 13px;
      font-weight: 600;
      display: none;
    }}
    .disclaimer {{
      font-size: 11px;
      color: #6B7280;
      text-align: center;
      line-height: 1.4;
      margin-top: auto;
    }}
    .cta-btn {{
      width: 100%;
      height: 54px;
      border: none;
      border-radius: 16px;
      background: #16A34A;
      color: #FFFFFF;
      font-size: 15px;
      font-weight: 700;
      cursor: pointer;
      flex-shrink: 0;
    }}
    .cta-btn.danger-cta {{ background: #111827; }}
  </style>
</head>
<body>
  <div class="sim-bar">
    <div class="sim-group">
      <span class="sim-label">신호등 결과</span>
      <button class="sim-btn active" data-mode="safe">🟢 안전 룰렛</button>
      <button class="sim-btn" data-mode="warn">🟡 주의 룰렛</button>
      <button class="sim-btn" data-mode="danger">🔴 위험 룰렛</button>
    </div>
    <div class="sim-group">
      <span class="sim-label">촬영 시각</span>
      <button class="sim-btn active" data-time="lunch">낮 12:20 (점심 근접)</button>
      <button class="sim-btn" data-time="dinner">오후 5:50 (저녁 근접)</button>
      <button class="sim-btn" data-time="night">밤 10:40 (심야)</button>
    </div>
  </div>

  <div class="phone-frame" id="phone">
    <div class="top-bar">
      <span class="brand">약신호등</span>
      <span class="top-action">+ 상비약 추가</span>
    </div>

    <div class="hero-stage">
      <div id="roulette-lottie"></div>
      <div class="analyzing-caption">
        <div class="analyzing-title">신호등을 돌려 확인하고 있어요</div>
        <div class="analyzing-sub">식약처 DUR · 내 상비약과 성분 대조 중</div>
      </div>
    </div>

    <div class="result-body">
      <div class="result-head">
        <div class="result-title" id="resultTitle">안심하고 함께 드셔도 돼요</div>
        <div class="result-sub" id="resultSub">먹고 있는 상비약·영양제와 부딪히는 성분이 없어요</div>
      </div>

      <div class="danger-banner" id="dangerBanner">
        🔴 병용금기: 이부프로펜정 ↔ 아스피린프로텍트정 함께 복용 금지
      </div>

      <div class="card">
        <div class="card-header">
          <span class="card-title">첫 복용을 언제 시작할까요?</span>
          <span class="tiny-link">시간 미세조정 ⚙</span>
        </div>

        <div class="tooltip-wrap">
          <div class="tooltip-bubble" id="tooltipBubble">
            💡 오후 12:20 촬영 · 점심시간과 가까워요! 식사 후 바로 첫 1포 드세요
          </div>
        </div>

        <div class="chip-row" id="chipRow">
          <button class="slot-chip active highlight-pulse" data-slot="0">
            <span class="chip-main">지금 바로</span>
            <span class="chip-sub">오늘 점심</span>
          </button>
          <button class="slot-chip" data-slot="1">
            <span class="chip-main">오늘 저녁</span>
            <span class="chip-sub">오후 6:30</span>
          </button>
          <button class="slot-chip" data-slot="2">
            <span class="chip-main">내일 아침</span>
            <span class="chip-sub">오전 8:00</span>
          </button>
        </div>

        <div class="schedule-strip" id="scheduleStrip">
          <span>첫 복용 <strong>오늘 점심(1포)</strong></span>
          <span>→</span>
          <span>완주 <strong>12/26 아침(9포)</strong></span>
        </div>
      </div>

      <div class="card">
        <div class="drug-row">
          <div>
            <div class="drug-name">록소프로펜나트륨정 60mg</div>
            <div class="drug-desc">소염·진통 완화 · 하루 3번 식후</div>
          </div>
          <span class="warn-tag">술 피하기</span>
        </div>
      </div>

      <div class="card">
        <div class="drug-row">
          <div>
            <div class="drug-name">레바미피드정 100mg</div>
            <div class="drug-desc">위 점막 보호 · 하루 3번 식후</div>
          </div>
          <span class="warn-tag">식후 30분</span>
        </div>
      </div>

      <p class="disclaimer">식약처 공공데이터 기반 참고 정보이며, 정확한 복약 지도는 의사·약사와 상담하세요.</p>
      <button class="cta-btn" id="ctaBtn">이대로 3일치 알람 한 번에 켜기</button>
    </div>
  </div>

  <script>
    const LOTTIE_DATA = {{
      safe: {safe_json},
      warn: {warn_json},
      danger: {danger_json}
    }};

    const MODE_COPY = {{
      safe: {{
        title: "안심하고 함께 드셔도 돼요",
        sub: "먹고 있는 상비약·영양제와 부딪히는 성분이 없어요",
        danger: "",
        cta: "이대로 3일치 알람 한 번에 켜기",
        dangerCta: false
      }},
      warn: {{
        title: "잠깐! 겹치는 성분이 1개 있어요",
        sub: "상비약 타이레놀과 해열진통 성분이 겹쳐요",
        danger: "🟡 성분중복 주의: 처방약을 드시는 동안 타이레놀은 잠시 멈춰주세요",
        cta: "확인했어요, 이대로 알람 켜기",
        dangerCta: false
      }},
      danger: {{
        title: "함께 드시면 안 되는 약이 있어요",
        sub: "복용 중인 아스피린과 병용금기 조합이에요",
        danger: "🔴 병용금기: 이부프로펜정 ↔ 아스피린프로텍트정 함께 복용 금지",
        cta: "약국·병원에 보여줄 큰 글씨 요약 보기",
        dangerCta: true
      }}
    }};

    const TIME_PRESETS = {{
      lunch: {{
        slot: 0,
        tipLeft: "44px",
        tip: "💡 오후 12:20 촬영 · 점심시간과 가까워요! 식사 후 바로 첫 1포 드세요"
      }},
      dinner: {{
        slot: 1,
        tipLeft: "152px",
        tip: "💡 오후 5:50 촬영 · 곧 저녁시간이에요! 저녁 식후부터 시작할까요?"
      }},
      night: {{
        slot: 2,
        tipLeft: "260px",
        tip: "🌙 밤 10:40 촬영 · 늦은 밤이에요. 내일 아침 식후부터 안전하게 시작해요"
      }}
    }};

    const SLOT_SCHEDULES = [
      ["오늘 점심(1포)", "12/26 아침(9포)"],
      ["오늘 저녁(1포)", "12/26 점심(9포)"],
      ["내일 아침(1포)", "12/26 저녁(9포)"]
    ];

    let currentMode = "safe";
    let currentTime = "lunch";
    let anim = null;
    let glideTimer = null;

    const phone = document.getElementById("phone");
    const container = document.getElementById("roulette-lottie");
    const tooltipBubble = document.getElementById("tooltipBubble");
    const scheduleStrip = document.getElementById("scheduleStrip");
    const dangerBanner = document.getElementById("dangerBanner");
    const ctaBtn = document.getElementById("ctaBtn");

    function selectSlot(idx) {{
      document.querySelectorAll(".slot-chip").forEach((c) => {{
        const isTarget = Number(c.dataset.slot) === idx;
        c.classList.toggle("active", isTarget);
        c.classList.toggle("highlight-pulse", isTarget);
      }});
      const [first, end] = SLOT_SCHEDULES[idx];
      scheduleStrip.innerHTML = `<span>첫 복용 <strong>${{first}}</strong></span><span>→</span><span>완주 <strong>${{end}}</strong></span>`;
    }}

    function applyTimePreset(timeKey) {{
      currentTime = timeKey;
      const preset = TIME_PRESETS[timeKey];
      tooltipBubble.textContent = preset.tip;
      tooltipBubble.style.setProperty("--tip-left", preset.tipLeft);
      selectSlot(preset.slot);
    }}

    function playFlow(mode, instantState) {{
      currentMode = mode;
      clearTimeout(glideTimer);
      phone.classList.remove("settled");

      const copy = MODE_COPY[mode];
      document.getElementById("resultTitle").textContent = copy.title;
      document.getElementById("resultSub").textContent = copy.sub;
      if (copy.danger) {{
        dangerBanner.style.display = "block";
        dangerBanner.textContent = copy.danger;
        dangerBanner.style.background = mode === "warn" ? "#FEF9C3" : "#FEE2E2";
        dangerBanner.style.color = mode === "warn" ? "#1F2937" : "#991B1B";
      }} else {{
        dangerBanner.style.display = "none";
      }}
      ctaBtn.textContent = copy.cta;
      ctaBtn.classList.toggle("danger-cta", copy.dangerCta);

      if (anim) anim.destroy();
      anim = lottie.loadAnimation({{
        container,
        renderer: "svg",
        loop: false,
        autoplay: !instantState,
        animationData: LOTTIE_DATA[mode]
      }});

      if (instantState === "spinning") {{
        anim.goToAndStop(45, true);
      }} else if (instantState === "settled") {{
        anim.goToAndStop(95, true);
        phone.classList.add("settled");
      }} else {{
        glideTimer = setTimeout(() => {{
          phone.classList.add("settled");
        }}, 1450);
      }}
    }}

    document.querySelectorAll("[data-mode]").forEach((btn) => {{
      btn.addEventListener("click", () => {{
        document.querySelectorAll("[data-mode]").forEach((b) => b.classList.remove("active"));
        btn.classList.add("active");
        playFlow(btn.dataset.mode, null);
      }});
    }});

    document.querySelectorAll("[data-time]").forEach((btn) => {{
      btn.addEventListener("click", () => {{
        document.querySelectorAll("[data-time]").forEach((b) => b.classList.remove("active"));
        btn.classList.add("active");
        applyTimePreset(btn.dataset.time);
      }});
    }});

    document.querySelectorAll(".slot-chip").forEach((chip) => {{
      chip.addEventListener("click", () => selectSlot(Number(chip.dataset.slot)));
    }});

    // URL query support for headless verification: ?state=spinning|settled&mode=safe|warn|danger&time=lunch|dinner|night
    const params = new URLSearchParams(window.location.search);
    const qState = params.get("state");
    const qMode = params.get("mode") || "safe";
    const qTime = params.get("time") || "lunch";
    if (qState) {{
      document.body.classList.add("capture-mode");
    }}
    applyTimePreset(qTime);
    playFlow(qMode, qState);
  </script>
</body>
</html>
"""


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    loop_d = build_roulette("loop")
    safe_d = build_roulette("safe")
    warn_d = build_roulette("warn")
    danger_d = build_roulette("danger")

    for name, payload in [
        ("dur_roulette_loop.json", loop_d),
        ("dur_roulette_safe.json", safe_d),
        ("dur_roulette_warn.json", warn_d),
        ("dur_roulette_danger.json", danger_d),
    ]:
        p = OUT_DIR / name
        p.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
        print(f"Wrote {p.name} ({p.stat().st_size} bytes)")

    html_path = OUT_DIR / "flow_preview.html"
    html_path.write_text(build_flow_preview_html(safe_d, warn_d, danger_d), encoding="utf-8")
    print(f"Wrote {html_path.name} ({html_path.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
