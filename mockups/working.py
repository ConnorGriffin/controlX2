"""A proposal, not locked: the mark a screen shows while the engine works on its answers.

Drawn over the built screens' own pictures (harmonic-ui picture tests), at 360x780 dp.
Every reading in them is made up. Writes now/w1-working.png.
"""
import os, subprocess
HERE = os.path.dirname(os.path.abspath(__file__)); OUT = f"{HERE}/now"
WEB = "/Users/connor/Code/harmonichq/harmonic/frontend"
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
SHOTS = os.path.abspath(f"{HERE}/../harmonic-ui/src/test/snapshots/roborazzi")
FONT = open(f"{WEB}/fonts/inter.css").read().replace("url(./", f"url(file://{WEB}/fonts/").replace("url('./", f"url('file://{WEB}/fonts/").replace('url("./', f'url("file://{WEB}/fonts/')
INK, META, CANVAS, SURF, BLUE = "#f2ede2", "#a49c90", "#0f0d0b", "#221e1b", "#7aa8e6"

CSS = f"""{FONT}*{{box-sizing:border-box;margin:0}}body{{background:#ecedf0;font-family:Inter,sans-serif}}
.sheet{{display:flex;gap:40px;padding:16px 30px 10px}}.cap{{font-size:17px;font-weight:500;color:#2a2c31;text-align:center;height:38px;line-height:30px}}
.note{{width:360px;font-size:14px;line-height:20px;color:#4a4d55;margin-top:12px}}
.ph{{width:360px;height:780px;background:{CANVAS};border-radius:30px;overflow:hidden;position:relative}}
.ph img{{position:absolute;top:0;left:0;width:360px;height:780px}}
.mark{{position:absolute;top:18px;right:60px;height:20px;display:flex;align-items:center;gap:6px;font-size:13px;font-weight:500;color:{META}}}
.empty{{position:absolute;left:0;right:0;top:270px;display:flex;flex-direction:column;align-items:center;gap:12px;text-align:center;padding:0 40px}}
.empty b{{font-size:17px;font-weight:600;color:{INK}}}.empty span{{font-size:15px;line-height:21px;color:{META}}}"""

# One arc of a ring, as the turning mark freezes in a picture: a quarter of the way round.
ring = lambda s, w: (f'<svg width="{s}" height="{s}" viewBox="0 0 24 24" fill="none" stroke-width="{w}" stroke-linecap="round">'
                     f'<circle cx="12" cy="12" r="9" stroke="{SURF}"/><path d="M12 3a9 9 0 0 1 9 9" stroke="{BLUE}"/></svg>')
phone = lambda shot, over: f'<div class="ph"><img src="file://{SHOTS}/{shot}.png">{over}</div>'
updating = f'<div class="mark">{ring(14, 3)}Updating</div>'
working = lambda what: (f'<div class="empty">{ring(32, 2.5)}<b>Working out {what}</b>'
                        '<span>The first answers on a phone can take a few minutes. They stay here after that.</span></div>')

shots = [
    ("No answers yet", phone("InsightsPictureTests/insights_noAnswersYet", working("Insights")),
     "In place of the empty page: what is happening, and that it is only the first time. The ring turns."),
    ("Older answers, updating", phone("OverviewPictureTests/overview_top", updating),
     "The last answers stay readable. A small mark beside the title turns until the new ones land; then it goes."),
    ("Day, updating", phone("DayPictureTests/day_today", updating),
     "The same mark on Day and Insights. Now and Pump never show it: they read the pump, not the engine."),
]
w, h = 30 + len(shots) * 400, 16 + 38 + 780 + 90
html = (f"<html><head><style>{CSS}</style></head><body><div class='sheet'>"
        + "".join(f"<div><div class='cap'>{c}</div>{p}<div class='note'>{n}</div></div>" for c, p, n in shots)
        + "</div></body></html>")
p = f"{OUT}/w1-working"
open(p + ".html", "w").write(html)
subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--allow-file-access-from-files", "--force-device-scale-factor=2",
                f"--window-size={w},{h}", "--virtual-time-budget=3000", f"--screenshot={p}.png", f"file://{p}.html"], check=True, capture_output=True, timeout=60)
os.remove(p + ".html")
