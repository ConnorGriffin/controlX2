"""Harmonic's phone screens, drawn at 360x780 dp. Every reading is made up."""
import math, os, re, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__)); OUT = f"{HERE}/now"
WEB = "/Users/connor/Code/harmonichq/harmonic/frontend"
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
FONT = open(f"{WEB}/fonts/inter.css").read().replace("url(./", f"url(file://{WEB}/fonts/").replace("url('./", f"url('file://{WEB}/fonts/").replace('url("./', f'url("file://{WEB}/fonts/')
INK, META, RULE, CANVAS, SURF, RAIL, BLUE, ONBLUE = "#f2ede2", "#a49c90", "#3f3833", "#0f0d0b", "#221e1b", "#2b2622", "#7aa8e6", "#0d1522"
OK, HIGH, LOW, MEAL = "#9bd98f", "#efcf4c", "#ee6457", "#86bdbd"
I = {"back": '<path d="M20 12H5M11 6l-6 6 6 6"/>', "del": '<path d="M21 5H9l-6 7 6 7h12zM12 9.500l5 5M17 9.500l-5 5"/>', "now": '<path d="M3 13h4l3-8 4 14 3-6h4"/>', "day": '<rect x="4" y="5" width="16" height="15" rx="2"/><path d="M4 10h16M9 3v4M15 3v4"/>', "queue": '<path d="M4 6h16M4 12h16M4 18h10"/>', "overview": '<path d="M5 20V11M12 20V5M19 20v-6"/>',
     "pump": '<rect x="3" y="6" width="18" height="12" rx="2.5"/><path d="M7 10h6v4H7zM17 10v4"/>', "drop": '<path d="M12 2.7l5.7 5.7a8 8 0 1 1-11.3 0z" fill="currentColor"/>',
     "carbs": '<path d="M10 7v10.9M14 6.1V17M16 7V3a1 1 0 0 1 1.707-.707 2.5 2.5 0 0 0 2.152.717 1 1 0 0 1 1.131 1.131 2.5 2.5 0 0 0 .717 2.152A1 1 0 0 1 21 8h-4M16.536 7.465a5 5 0 0 0-7.072 0l-2 2a5 5 0 0 0 0 7.07 5 5 0 0 0 7.072 0l2-2a5 5 0 0 0 0-7.07M8 17v4a1 1 0 0 1-1.707.707 2.5 2.5 0 0 0-2.152-.717 1 1 0 0 1-1.131-1.131 2.5 2.5 0 0 0-.717-2.152A1 1 0 0 1 3 16h4"/>',
     "gear": re.search(r"settings: \(\s*<>(.*?)</>", open(f"{WEB}/ui/icons.tsx").read(), re.S).group(1), "up": '<path d="M6 18L18 6M8 6h10v10"/>'}
icon = lambda n, s=24, c="currentColor", w=1.7: f'<svg width="{s}" height="{s}" viewBox="0 0 24 24" fill="none" stroke="{c}" color="{c}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round">{I[n]}</svg>'
def smooth(p):
    d = f"M{p[0][0]:.1f} {p[0][1]:.1f}"
    for i in range(len(p)-1):
        a, b, c, e = p[max(i-1, 0)], p[i], p[i+1], p[min(i+2, len(p)-1)]
        d += f"C{b[0]+(c[0]-a[0])/6:.1f} {b[1]+(c[1]-a[1])/6:.1f} {c[0]-(e[0]-b[0])/6:.1f} {c[1]-(e[1]-b[1])/6:.1f} {c[0]:.1f} {c[1]:.1f}"
    return d
V = [118 + 80*math.exp(-((i-13)/6)**2) - 16*math.exp(-((i-28)/5)**2) + 32/(1+math.exp(-(i-33)/1.8))*.85 for i in range(37)]
def chart(w, h):
    k = h   # each chart height has its own colour scale
    x0, x1, y0, y1 = 0, w-34, 14, h-44; Y = lambda g: y1-(g-50)/170*(y1-y0); p = [(x0+(x1-x0)*i/36, Y(g)) for i, g in enumerate(V)]
    s = lambda g, c: f'<stop offset="{(Y(g)-Y(220))/(Y(50)-Y(220)):.3f}" stop-color="{c}"/>'
    X = lambda i: x0+(x1-x0)*i/36
    return (f'<svg width="{w}" height="{h}" style="display:block"><defs><linearGradient id="z{k}" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="{Y(220)}" y2="{Y(50)}">{s(181,HIGH)}{s(179,OK)}{s(71,OK)}{s(69,LOW)}</linearGradient><linearGradient id="f{k}" x2="0" y2="1"><stop stop-color="#7f9bbf" stop-opacity=".34"/><stop offset="1" stop-color="#7f9bbf" stop-opacity="0"/></linearGradient></defs>'
        + "".join(f'<path d="M0 {Y(g)}H{x1+6}" stroke="#7ec476" stroke-opacity=".6" stroke-width="1.5" stroke-dasharray="1 6" stroke-linecap="round"/><text x="{w}" y="{Y(g)+4}" text-anchor="end" font-size="12" fill="{META}">{g}</text>' for g in (180, 70))
        + f'<path d="{smooth(p)}L{x1} {y1+8}L0 {y1+8}Z" fill="url(#f{k})"/><path d="{smooth(p)}" fill="none" stroke="url(#z{k})" stroke-width="3.500" stroke-linecap="round"/><circle cx="{x1}" cy="{p[-1][1]}" r="10" fill="{HIGH if V[-1] > 180 else OK}" opacity=".28"/><circle cx="{x1}" cy="{p[-1][1]}" r="5.500" fill="#fff" stroke="{HIGH if V[-1] > 180 else OK}" stroke-width="3"/>'
        + "".join(f'<circle cx="{X(i)}" cy="{y1+10}" r="5" fill="{BLUE}"/>' for i in (9, 28))
        + "".join(f'<text x="{X(i)}" y="{h-6}" text-anchor="{a}" font-size="12" fill="{META}">{t}</text>' for i, t, a in ((0, "11:30", "start"), (12, "12:30", "middle"), (24, "1:30", "middle"), (36, "2:30", "middle"))) + '</svg>')
CSS = f"""{FONT}*{{box-sizing:border-box;margin:0}}body{{background:#ecedf0;font-family:Inter,sans-serif;font-variant-numeric:tabular-nums}}
.sheet{{display:flex;gap:40px;padding:16px 30px 30px}}.cap{{font-size:17px;font-weight:500;color:#2a2c31;text-align:center;height:38px;line-height:30px}}
.ph{{width:360px;height:780px;background:{CANVAS};color:{INK};border-radius:30px;overflow:hidden;position:relative;display:flex;flex-direction:column}}
.sb{{height:32px;padding:10px 20px 0;display:flex;justify-content:space-between;font-size:13px;font-weight:500}}
.bar{{height:56px;padding:0 4px 0 20px;display:flex;align-items:center;justify-content:space-between;font-size:22px;font-weight:600}}.ib{{width:48px;height:48px;display:grid;place-items:center;color:{META}}}
.main{{flex:1;padding:0 20px;display:flex;flex-direction:column;min-height:0}}
.num{{display:flex;align-items:center;gap:12px;font-size:76px;font-weight:500;letter-spacing:-.03em;line-height:76px}}.ago{{font-size:15px;color:{META};margin-top:4px}}
.seg{{display:flex;background:{SURF};border-radius:12px;padding:3px;margin-top:10px}}.seg b{{flex:1;height:34px;display:grid;place-items:center;font-size:14px;font-weight:500;color:{META};border-radius:9px}}.seg .on{{background:{RULE};color:{INK}}}
.st{{display:flex;background:{SURF};border-radius:16px;margin-top:14px}}.st div{{flex:1;padding:12px 12px;white-space:nowrap}}.st div+div{{border-left:1px solid {RULE}}}.st i{{font-style:normal;display:block;font-size:12px;color:{META}}}.st b{{font-size:20px;font-weight:600;display:block;margin-top:3px}}.st u{{text-decoration:none;font-size:13px;font-weight:400;color:{META}}}
.act{{display:flex;gap:12px;padding:12px 20px 14px}}.btn{{height:56px;border-radius:16px;display:flex;align-items:center;justify-content:center;gap:8px;font-size:17px;font-weight:600;flex:1}}.p{{background:{BLUE};color:{ONBLUE}}}.q{{background:{RAIL}}}
.nav{{height:80px;background:{SURF};display:flex;padding-top:10px}}.nav div{{flex:1;display:flex;flex-direction:column;align-items:center;gap:4px;font-size:12px;font-weight:500;color:{META}}}.nav span{{width:56px;height:30px;border-radius:15px;display:grid;place-items:center}}.nav .on{{color:{INK}}}.nav .on span{{background:#2f4058;color:{BLUE}}}
.fab{{position:absolute;right:16px;bottom:96px;display:flex;flex-direction:column;align-items:flex-end;gap:12px}}.fab .btn{{flex:none;padding:0 20px;box-shadow:0 4px 12px #000a}}.fab .q{{height:48px;font-size:15px;padding:0 16px}}"""
I["insights"] = '<path d="M9 18h6M10 21h4M12 3a6 6 0 0 0-3.600 10.800c.7.600 1.100 1.300 1.100 2.200h5c0-.9.400-1.600 1.100-2.200A6 6 0 0 0 12 3z"/>'
BADGE = '<em class="bdg">!</em>'
NAV = lambda on, badge=False: '<div class="nav">' + "".join(f'<div class="{"on" if n == on else ""}"><span style="position:relative">{icon(n)}{BADGE if badge and n == "pump" else ""}</span>{n.title()}</div>' for n in ("now", "day", "insights", "overview", "pump")) + '</div>'
BAR = lambda t: f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar">{t}<div class="ib">{icon("gear")}</div></div>'
def now(act, row="", tall=236):
    b = f'<div class="btn p">{icon("drop", 22)}Bolus</div>'; c = f'<div class="btn q">{icon("carbs", 22, MEAL)}Log carbs</div>'
    body = (f'<div class="main"><div class="num">142{icon("up", 40, OK, 2.6)}</div><div class="ago">3 min ago</div><div style="margin-top:8px">{chart(320, tall)}</div>'
        f'<div class="seg"><b class="on">3h</b><b>6h</b><b>12h</b><b>24h</b></div>'
        f'<div class="st"><div><i>On board</i><b>2.45 <u>U</u></b></div><div><i>Bolus 40m ago</i><b>3.15 <u>U</u></b></div><div><i>Basal</i><b>0.85 <u>U/h</u></b></div></div>{row}</div>')
    return f'<div class="ph">{BAR("Now")}{body}' + (f'<div class="act">{b}{c}</div>' if act == "dock" else f'<div class="fab">{c}{b}</div>') + NAV("now") + '</div>'
CSS += f""".bdg{{position:absolute;top:-3px;right:8px;width:17px;height:17px;border-radius:9px;background:{LOW};color:#1f0a08;font:700 12px/17px Inter;text-align:center}}
.row{{display:flex;align-items:center;justify-content:space-between;height:64px;padding:0 16px;font-size:17px}}.row+.row{{border-top:1px solid {RULE}}}.row b{{font-size:22px;font-weight:600}}.row u{{text-decoration:none;color:{META};font-size:15px;font-weight:400}}
.card{{background:{SURF};border-radius:16px}}.tot{{flex:1;display:flex;align-items:center;justify-content:space-between}}.tot .n{{font-size:64px;font-weight:600;letter-spacing:-.03em;text-align:center;line-height:64px}}.tot .n u{{text-decoration:none;font-size:22px;color:{META};font-weight:400;letter-spacing:0}}.rnd{{width:56px;height:56px;border-radius:28px;background:{RAIL};display:grid;place-items:center;font-size:30px;font-weight:400}}
.kb{{background:#1a1715;padding:8px 8px 22px;display:grid;grid-template-columns:repeat(4,1fr);gap:6px}}.kb span{{height:46px;border-radius:8px;background:#332e2a;display:grid;place-items:center;font-size:22px}}.kb .d{{background:#26221f;color:{META}}}"""
def bolus():
    caret = f'<s style="display:inline-block;width:2px;height:26px;background:{BLUE};vertical-align:-5px;margin-left:2px"></s>'
    bar = f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar" style="padding-left:4px;justify-content:flex-start;gap:4px"><div class="ib">{icon("back", 24, INK)}</div>Bolus</div>'
    rows = f'<div class="card"><div class="row" style="box-shadow:inset 0 0 0 2px {BLUE};border-radius:16px 16px 0 0"><span>Carbs</span><b>45{caret} <u>g</u></b></div><div class="row"><span>Glucose</span><b style="display:flex;align-items:center;gap:6px">142{icon("up", 20, OK, 2.6)}</b></div><div class="row"><span>On board</span><b>2.45 <u>U</u></b></div></div>'
    tot = '<div class="tot"><div class="rnd">−</div><div class="n">4.50 <u>U</u></div><div class="rnd">+</div></div>'
    kb = '<div class="kb">' + "".join(f'<span class="{"d" if k in "−␣⌫.,✓" else ""}">{k if k != "⌫" else icon("del", 22, META)}</span>' for k in "123−456␣789⌫,0.✓") + '</div>'
    return f'<div class="ph">{bar}<div class="main">{rows}{tot}</div><div class="act" style="padding-top:0"><div class="btn p">Deliver</div></div>{kb}</div>'
CSS += f""".ctx{{display:flex;gap:20px;font-size:15px;color:{META};align-items:center;height:28px}}.ctx span{{display:flex;align-items:center;gap:5px}}.ctx b{{color:{INK};font-weight:500}}
.one{{background:{SURF};border-radius:20px;margin-top:14px}}.one .c{{display:flex;justify-content:space-between;align-items:baseline;padding:16px 20px 14px;border-bottom:1px solid {RULE};font-size:17px;color:{META}}}.one .c b{{font-size:34px;font-weight:600;color:{INK}}}.one .c u,.hero u{{text-decoration:none;font-weight:400;color:{META};font-size:20px}}
.one .d{{display:flex;align-items:center;justify-content:space-between;padding:20px 16px 22px}}.hero{{font-size:72px;line-height:72px;font-weight:600;letter-spacing:-.03em}}.hero u{{font-size:26px;letter-spacing:0}}
.mid{{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:18px}}.fld{{display:flex;align-items:baseline;gap:8px;background:{SURF};border-radius:16px;padding:10px 22px;font-size:28px;font-weight:600;border:2px solid {BLUE}}}.fld u{{text-decoration:none;font-size:18px;font-weight:400;color:{META}}}"""
def bolus2(kind):
    base = bolus(); caret = re.search(r'<s .*?</s>', base).group(0); head = base[:base.index('<div class="main">')]; tail = base[base.index('<div class="act"'):]
    ctx = f'<div class="ctx"{" style=justify-content:center" if kind == "B" else ""}><span><b>142</b>{icon("up", 15, OK, 2.6)}</span><span><b>2.45 U</b> on board</span></div>'
    step = lambda t: f'<div class="rnd">{t}</div>'
    if kind == "A": mid = f'{ctx}<div class="one" style="flex:1;display:flex;flex-direction:column;margin-bottom:12px"><div class="c"><span>Carbs</span><b>45{caret} <u>g</u></b></div><div class="d" style="flex:1">{step("−")}<div class="hero" style="font-size:84px;line-height:84px">4.50 <u>U</u></div>{step("+")}</div></div>'
    else: mid = f'{ctx}<div class="mid"><div class="fld"><span>45{caret}</span><u>g carbs</u></div><div style="display:flex;align-items:center;justify-content:space-between;width:100%">{step("−")}<div class="hero" style="font-size:88px;line-height:88px">4.50 <u>U</u></div>{step("+")}</div></div>'
    return f'{head}<div class="main">{mid}</div>{tail}'
CSS += f""".two{{display:flex;gap:12px;margin-top:8px}}.in{{flex:1;background:{SURF};border-radius:16px;padding:14px 16px 16px;border:2px solid transparent}}.in.on{{border-color:{BLUE}}}.in i,.dose i{{font-style:normal;display:block;font-size:15px;color:{META}}}
.in b,.dose b{{display:flex;align-items:baseline;gap:6px;font-size:44px;font-weight:600;letter-spacing:-.02em;line-height:52px;margin-top:4px}}.in u,.dose u{{text-decoration:none;font-size:18px;font-weight:400;color:{META};letter-spacing:0}}.dose{{padding:22px 18px 0}}
.calc{{margin-top:8px}}.ln{{display:flex;justify-content:space-between;align-items:center;padding:16px 0;border-bottom:1px solid {RULE}}}.ln i{{font-style:normal;display:block;font-size:17px}}.ln em{{font-style:normal;display:block;font-size:14px;color:{META};margin-top:3px}}.ln b{{font-size:22px;font-weight:600}}.ln u{{text-decoration:none;font-size:15px;font-weight:400;color:{META}}}"""
def entry():
    base = bolus(); caret = re.search(r'<s .*?</s>', base).group(0).replace("height:26px", "height:38px").replace("-5px", "-6px"); head = base[:base.index('<div class="main">')]; tail = base[base.index('<div class="act"'):].replace("Deliver", "Next")
    return (f'{head}<div class="main"><div class="two"><div class="in on"><i>Carbs</i><b><span>45{caret}</span><u>g</u></b></div><div class="in"><i>Blood sugar</i><b>212</b></div></div>'
            f'<div class="in" style="flex:1;margin:12px 0;display:flex;flex-direction:column;align-items:center;justify-content:center"><i>Bolus</i><b style="font-size:64px;line-height:72px">6.70 <u style="font-size:24px">U</u></b></div></div>{tail}')
def recap():
    base = bolus(); head = base[:base.index('<div class="main">')]
    ln = lambda n, how, u: f'<div class="ln"><div><i>{n}</i>{"<em>"+how+"</em>" if how else ""}</div><b>{u} <u>U</u></b></div>'
    return (f'{head}<div class="main"><div class="calc">{ln("Carbs", "45 g, 1 U per 10 g", "4.50")}{ln("Blood sugar", "212, target 110, 1 U per 34", "+ 3.00")}{ln("On board", "", "− 0.80")}</div>'
            f'<div style="display:flex;align-items:center;justify-content:space-between;padding-top:24px"><span style="font-size:17px;font-weight:600">Bolus</span><span style="display:flex;align-items:center;gap:14px"><div class="rnd">−</div><div class="hero" style="font-size:52px;line-height:56px">6.70 <u>U</u></div><div class="rnd">+</div></span></div></div><div class="act" style="padding-bottom:40px"><div class="btn p">Deliver</div></div></div>')
CSS += f""".over{{position:absolute;inset:0;background:#000a}}.sheet2{{position:absolute;left:0;right:0;bottom:0;background:{SURF};border-radius:28px 28px 0 0;box-shadow:0 -8px 30px #0008;display:flex;flex-direction:column}}.sheet2 .hd{{width:36px;height:4px;border-radius:2px;background:#6b6259;margin:12px auto 10px}}.sheet2 h3{{font-size:20px;font-weight:600;display:flex;align-items:center;gap:8px;height:32px}}
.sheet2 .pad{{padding:0 20px 18px}}.sheet2 .in{{background:{RAIL};padding:10px 14px 12px}}.sheet2 .in b{{font-size:34px;line-height:40px;margin-top:2px}}.sheet2 .two{{margin-top:12px}}.sheet2 .ln{{padding:12px 0}}.sheet2 .rnd{{background:{RULE};width:48px;height:48px;font-size:26px}}.sheet2 .kb{{border-top:1px solid {RULE}}}"""
def panel(step):
    base = bolus(); caret = re.search(r'<s .*?</s>', base).group(0).replace("height:26px", "height:30px"); kb = base[base.index('<div class="kb">'):-6]
    ln = lambda n, how, u: f'<div class="ln"><div><i>{n}</i>{"<em>"+how+"</em>" if how else ""}</div><b>{u} <u>U</u></b></div>'
    if step == 1: body = (f'<div class="pad"><h3>Bolus</h3><div class="two"><div class="in on"><i>Carbs</i><b><span>45{caret}</span><u>g</u></b></div><div class="in"><i>Blood sugar</i><b>212</b></div></div>'
        f'<div style="display:flex;align-items:center;justify-content:space-between;margin-top:14px"><div style="padding-left:16px"><div style="font-size:15px;color:{META}">Bolus</div><div class="hero" style="font-size:40px;line-height:46px">6.70 <u>U</u></div></div><div class="btn p" style="flex:none;width:154px">Next</div></div></div>{kb}')
    elif step == "carbs": body = (f'<div class="pad"><h3>Log carbs</h3><div style="display:flex;align-items:stretch;gap:12px;margin-top:12px"><div class="in on" style="border-color:{MEAL}"><i>Carbs</i><b><span>20{caret.replace(BLUE, MEAL)}</span><u>g</u></b></div>'
        f'<div class="btn" style="height:auto;background:{MEAL};color:#071c1c">Log</div></div></div>{kb}')
    else: body = (f'<div class="pad" style="padding-bottom:34px"><h3 style="margin-left:-6px">{icon("back", 22, INK)}Bolus</h3>{ln("Carbs", "45 g, 1 U per 10 g", "4.50")}{ln("Blood sugar", "212, target 110, 1 U per 34", "+ 3.00")}{ln("On board", "", "− 0.80")}'
        f'<div style="display:flex;align-items:center;justify-content:space-between;padding:16px 0"><span style="font-size:17px;font-weight:600">Bolus</span><span style="display:flex;align-items:center;gap:14px"><div class="rnd">−</div><div class="hero" style="font-size:44px;line-height:48px">6.70 <u>U</u></div><div class="rnd">+</div></span></div><div class="btn p">Deliver</div></div>')
    behind = high()
    return behind[:-6] + f'<div class="over"></div><div class="sheet2"><div class="hd"></div>{body}</div></div>'
def high(html=None, **k):
    global V; keep = V; V = [112 + 100/(1+math.exp(-(i-26)/3.6)) + 6*math.sin(i/4) for i in range(37)]; V = [v + (212 - V[-1])*i/36 for i, v in enumerate(V)]
    try: return now("dock", "", 290).replace("142" + icon("up", 40, OK, 2.6), f'<span style="color:{HIGH}">212</span>' + icon("up", 40, HIGH, 2.6)).replace("2.45 <u>U</u>", "0.80 <u>U</u>")
    finally: V = keep
I["check"] = '<path d="M5 12.5l4.500 4.500L19 7.500"/>'; I["x"] = '<path d="M6 6l12 12M18 6L6 18"/>'
def sent():
    return high()[:-6] + (f'<div class="over"></div><div class="sheet2"><div class="hd"></div><div class="pad" style="padding:22px 20px 56px;display:flex;flex-direction:column;align-items:center"><div style="width:64px;height:64px;border-radius:32px;background:{BLUE};display:grid;place-items:center">{icon("check", 36, ONBLUE, 2.8)}</div>'
        f'<div class="hero" style="font-size:48px;line-height:56px;margin-top:16px">6.70 <u>U</u></div><div style="font-size:17px;color:{META};margin-top:4px">Sent to pump</div></div></div></div>')
def running():
    return high().replace(f'<div class="btn p">{icon("drop", 22)}Bolus</div>', f'<div class="btn" style="background:{LOW};color:#1f0a08">{icon("x", 20, "currentColor", 2.4)}Cancel bolus</div>').replace("<i>Bolus 40m ago</i><b>3.15 <u>U</u></b>", "<i>Bolus sent</i><b>6.70 <u>U</u></b>")
AMBER = "#d7a75c"
I["unlink"] = '<path d="M9 7H7a5 5 0 0 0 0 10h2M15 7h2a5 5 0 0 1 4 8M8 12h3M4 3l16 18"/>'
def noread(n=26):
    h = now("dock", "", 290); w, t = 320, 290; x1, y0, y1 = w-34, 14, t-44; X = lambda i: x1*i/36; Y = lambda g: y1-(g-50)/170*(y1-y0)
    svg = chart(w, t).replace("z290", "zn").replace("f290", "fn"); p = [(X(i), Y(V[i])) for i in range(n+1)]; full = [(X(i), Y(V[i])) for i in range(37)]
    svg = svg.replace(f'{smooth(full)}L{x1} {y1+8}', f'{smooth(p)}L{X(n)} {y1+8}').replace(smooth(full), smooth(p))
    svg = re.sub(r'<circle cx="[^"]*" cy="[^"]*" r="10"[^>]*/><circle[^>]*r="5.500"[^>]*/>', f'<path d="M{X(n)+12} {p[-1][1]}H{x1-10}" stroke="{META}" stroke-width="3" stroke-dasharray="0 8" stroke-linecap="round"/><circle cx="{X(n)}" cy="{p[-1][1]}" r="5.500" fill="{OK}"/><circle cx="{x1}" cy="{p[-1][1]}" r="5.500" fill="none" stroke="{META}" stroke-width="2.500"/>', svg)
    words = f'<span style="height:76px;display:flex;align-items:center;font-size:44px;font-weight:500;letter-spacing:-.02em;color:{AMBER}">No reading</span>'
    return h.replace(chart(w, t), svg).replace("142" + icon("up", 40, OK, 2.6), words).replace('<div class="ago">3 min ago</div>', '<div class="ago">&nbsp;</div>')
def nopump():
    return (now("dock", "", 290).replace(f'<div class="btn p">{icon("drop", 22)}Bolus</div>', f'<div class="btn" style="background:{SURF};color:#766d63">{icon("drop", 22)}Bolus</div>')
        .replace("<div><i>On board</i><b>2.45 <u>U</u></b></div><div><i>Bolus 40m ago</i><b>3.15 <u>U</u></b></div><div><i>Basal</i><b>0.85 <u>U/h</u></b></div>", f'<div style="display:flex;align-items:center;gap:10px;height:66px;padding:0 16px;color:{AMBER};font-size:17px;font-weight:500">{icon("unlink", 22, AMBER, 2)}Pump not connected</div>').replace(NAV("now"), NAV("now", True)))
def shoot(name, items):
    if len(sys.argv) > 1 and name not in sys.argv[1:]: return
    w, h = len(items)*400+20, 864; p = f"{OUT}/{name}"
    open(p+".html", "w").write(f'<!doctype html><meta charset="utf-8"><style>{CSS}</style><div class="sheet">' + "".join(f'<div><div class="cap">{c}</div>{b}</div>' for c, b in items) + '</div>')
    subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--allow-file-access-from-files", "--force-device-scale-factor=2", f"--window-size={w},{h}", "--virtual-time-budget=3000", f"--screenshot={p}.png", f"file://{p}.html"], check=True, capture_output=True, timeout=60); os.remove(p+".html")
shoot("p1-actions", [("A. Buttons side by side", now("dock")), ("B. Floating buttons", now("fab"))])
LIT = f"""<style>.lit .ph{{background:radial-gradient(330px 300px at 50% -60px,rgba(79,134,214,.50),transparent) {CANVAS}}}
.lit .btn{{box-shadow:0 5px 12px #000b,inset 0 1.5px 0 #ffffff59}}.lit .p{{background:linear-gradient(#a9cbfa,#4f86d6)}}.lit .q{{background:linear-gradient(#4a4f58,#1d1f23)}}
.lit .st{{background:linear-gradient(#2c3037,#1c1e22);box-shadow:inset 0 1px 0 #ffffff2e}}.lit .seg{{background:#1c1e22}}.lit .seg .on{{background:#3a404a;box-shadow:inset 0 1px 0 #ffffff40}}.lit .nav{{background:#1a1c20}}.lit .st div+div{{border-color:#3a404a}}
.lit svg path[stroke^="url(#z"]{{filter:drop-shadow(0 0 6px rgba(155,217,143,.65))}}</style>"""
shoot("p2-look", [("A. Harmonic's website look", now("dock")), ("B. The watch's look", f'{LIT}<div class="lit">{now("dock")}</div>')])

PUMP = f'<div class="st" style="margin-top:8px"><div><i>Control-IQ</i><b>On</b></div><div><i>Insulin left</i><b>142 <u>U</u></b></div><div><i>Battery</i><b>78 <u>%</u></b></div></div>'
shoot("p3-pump", [("A. Always show the pump", now("dock", PUMP, 222)), ("B. Only when something's wrong", now("dock", "", 290))])

shoot("p4-bolus", [("Bolus", bolus())])
shoot("now", [("Now", now("dock", "", 290)), ("Now, pump needs you", now("dock", "", 290).replace(NAV("now"), NAV("now", True)))])

shoot("p5-bolus", [("A. One card", bolus2("A")), ("B. Dose front and centre", bolus2("B"))])

shoot("p6-bolus", [("1. Enter", entry()), ("2. Recap", recap())])

shoot("p7-panel", [("1. Enter", panel(1)), ("2. Recap", panel(2))])

shoot("p8-carbs", [("Bolus, with the label", panel(1)), ("Log carbs", panel("carbs"))])

shoot("p9-sent", [("1. Right after Deliver", sent()), ("2. While the bolus runs", running())])

shoot("p10-states", [("No reading for 30 minutes", noread()), ("Pump not connected", nopump())])

shoot("p11-noreading", [("No reading for 30 minutes", noread())])

def amber():
    words = re.search(r'<span style="height:76px[^>]*>No reading</span>', noread()).group(0); d = f'<span style="width:46px;height:9px;border-radius:5px;background:{AMBER}"></span>'
    return noread().replace(words, f'<span style="height:76px;display:flex;align-items:center;gap:12px">{d*2}</span>').replace('<div class="ago">&nbsp;</div>', f'<div class="ago" style="color:{AMBER}">No reading</div>')
shoot("p12-amber", [("Amber dashes", amber()), ("Just the words", noread())])
import random, base64
I["down"] = '<path d="M6 9l6 6 6-6"/>'; I["next"] = '<path d="M9 5l7 7-7 7"/>'; I["moon"] = '<path d="M20 14.500A8 8 0 1 1 9.500 4a6.500 6.500 0 0 0 10.500 10.500z"/>'
I["grow"] = '<path d="M14 4h6v6M10 20H4v-6M20 4l-7 7M4 20l7-7"/>'
DROPO = '<path d="M12 2.7l5.7 5.7a8 8 0 1 1-11.3 0z"/>'; I["corr"] = DROPO
EV = [(6.9, "drop"), (8.3, "corr"), (10.3, "corr"), (13.2, "drop"), (14.8, "drop"), (16.3, "corr"), (18.6, "drop"), (21.3, "drop")]
CNT = f'<em class="bdg" style="background:{RULE};color:{INK};font-weight:600">1</em>'
def daychart(w=320, h=262):
    random.seed(4); x1 = w-34; X = lambda t: x1*t/24; y0, y1 = 8, h-102; B = y1+54; Y = lambda g: y1-(g-50)/190*(y1-y0)
    K = [(0,98),(3,102),(6,96),(7.2,112),(8.8,176),(10,168),(11.6,112),(13,92),(14,132),(15,214),(17.4,220),(18.8,164),(20.4,204),(22,150),(23,166),(24,196)]
    def val(t):
        for (a, u), (b, v) in zip(K, K[1:]):
            if a <= t <= b: f = (t-a)/(b-a); f = f*f*(3-2*f); return u+(v-u)*f
    pa = [(X(i/4), Y(val(i/4))) for i in range(37)]; pb = [(X(i/4), Y(val(i/4))) for i in range(45, 97)]; s = lambda g, c: f'<stop offset="{(Y(g)-Y(240))/(Y(50)-Y(240)):.3f}" stop-color="{c}"/>'
    bas = "".join(f'<rect x="{X(i/3):.1f}" y="{(B-v if v > 0 else B):.1f}" width="3" height="{abs(v):.1f}" rx="1" fill="{"#a49c90" if v > 0 else "#6b6259"}"/>' for i in range(72) for v in [(-1 if val(i/3) < 118 else 1)*(3+random.random()*10 + (9 if val(i/3) > 195 else 0))])
    return (f'<svg width="{w}" height="{h}" style="display:block"><defs><linearGradient id="dz{h}" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="{Y(240)}" y2="{Y(50)}">{s(181,HIGH)}{s(179,OK)}{s(71,OK)}{s(69,LOW)}</linearGradient><linearGradient id="df{h}" x2="0" y2="1"><stop stop-color="#7f9bbf" stop-opacity=".34"/><stop offset="1" stop-color="#7f9bbf" stop-opacity="0"/></linearGradient></defs>'
        + f'<rect width="{X(7)}" height="{y1+76}" rx="8" fill="#ffffff" opacity=".035"/><rect x="{X(23)}" width="{X(1)}" height="{y1+76}" rx="6" fill="#ffffff" opacity=".035"/><g transform="translate(6 6)">{icon("moon", 15, META)}</g>'
        + "".join(f'<path d="M0 {Y(g)}H{x1+6}" stroke="#7ec476" stroke-opacity=".6" stroke-width="1.5" stroke-dasharray="1 6" stroke-linecap="round"/><text x="{w}" y="{Y(g)+4}" text-anchor="end" font-size="12" fill="{META}">{g}</text>' for g in (180, 70))
        + "".join(f'<path d="{smooth(q)}L{q[-1][0]} {y1+4}L{q[0][0]} {y1+4}Z" fill="url(#df{h})"/><path d="{smooth(q)}" fill="none" stroke="url(#dz{h})" stroke-width="3" stroke-linecap="round"/>' for q in (pa, pb))
        + f'<g transform="translate({X(13.2)-8} {y1-10})" fill="none" stroke="{INK}" stroke-width="1.6" stroke-linecap="round"><path d="M1 13H15"/><circle cx="3.500" cy="9" r="1.5"/><circle cx="8" cy="7" r="1.5"/><circle cx="12.500" cy="3.500" r="1.5"/></g>'
        + "".join(f'<g transform="translate({X(t)-8} {y1+8})">{icon(k, 16, MEAL if k == "drop" else INK, 2)}</g>' for t, k in EV)
        + bas + f'<defs><pattern id="ht{h}" width="4" height="4" patternUnits="userSpaceOnUse" patternTransform="rotate(45)"><rect width="4" height="4" fill="{CANVAS}"/><rect width="1.8" height="4" fill="{INK}"/></pattern></defs><rect x="{X(11.1)}" y="{B}" width="6" height="16" fill="url(#ht{h})" stroke="{INK}" stroke-width="1"/><path d="M0 {B}H{x1}" stroke="{META}" stroke-width="1" stroke-dasharray="3 3"/><text x="{w}" y="{B+4}" text-anchor="end" font-size="12" fill="{META}">Basal</text>'
        + "".join(f'<text x="{X(t)}" y="{h-8}" text-anchor="{a}" font-size="12" fill="{META}">{l}</text>' for t, l, a in ((0, "12 AM", "start"), (6, "6 AM", "middle"), (12, "12 PM", "middle"), (18, "6 PM", "middle"), (24, "12 AM", "middle"))) + '</svg>')
def day():
    cnt = CNT
    hatch = "repeating-linear-gradient(135deg,#d9d2c6 0 2px,#3f3833 2px 5px)"; parts = [("Basal", "29.40", 47, "#6b6259"), ("Meal", "22.10", 35, MEAL), ("Correction", "4.20", 7, "#d9d2c6"), ("Control-IQ", "6.80", 11, hatch)]
    bar = "".join(f'<span style="flex:{n};background:{c};border-radius:3px"></span>' for _, _, n, c in parts)
    leg = "".join(f'<div style="white-space:nowrap"><div style="display:flex;align-items:center;gap:5px;font-size:12px;color:{META}"><span style="width:8px;height:8px;border-radius:2px;background:{c}"></span>{n}</div><div style="font-size:17px;font-weight:600;margin-top:2px">{u}</div></div>' for n, u, _, c in parts)
    row = lambda t, k, n, g, u: f'<div style="display:flex;align-items:center;height:48px;border-bottom:1px solid {RULE};font-size:15px"><span style="width:80px;color:{META}">{t}</span>{icon(k, 18, MEAL if k == "drop" else INK, 2)}<span style="flex:1;margin-left:10px">{n}</span><span style="color:{META};margin-right:16px">{g}</span><b style="font-weight:600">{u} <span style="font-weight:400;color:{META}">U</span></b></div>'
    top = f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar"><span style="display:flex;align-items:center;gap:6px">Sun 25 May{icon("down", 20, BLUE, 2.2)}</span><div class="ib">{icon("gear")}</div></div>'
    body = (f'<div style="margin-top:4px;position:relative">{daychart()}<div style="position:absolute;right:-6px;top:-8px;width:32px;height:32px;display:grid;place-items:center">{icon("grow", 18, META, 2)}</div></div><div style="display:flex;align-items:center;gap:10px;background:{SURF};border-radius:16px;height:52px;padding:0 14px 0 16px;margin-top:10px;flex:none;font-size:17px;font-weight:500"><svg width="12" height="11"><path d="M0 0H12L6 11Z" fill="{LOW}"/></svg><span style="flex:1">Lows</span><span style="color:{META}">1</span>{icon("next", 18, META, 2)}</div>'
        f'<div style="background:{SURF};border-radius:16px;padding:14px 16px;margin-top:12px;flex:none"><div style="display:flex;justify-content:space-between;align-items:baseline"><span style="font-size:15px;color:{META}">Insulin</span><b style="font-size:22px;font-weight:600">62.40 <span style="font-size:15px;font-weight:400;color:{META}">U</span></b></div><div style="display:flex;gap:2px;height:12px;margin:10px 0 12px">{bar}</div><div style="display:flex;justify-content:space-between">{leg}</div></div>'
        f'<div style="margin-top:8px;flex:none">{row("6:55 AM", "drop", "Meal", "13 g", "1.86")}{row("8:20 AM", "corr", "Correction", "", "1.30")}{row("10:20 AM", "corr", "Correction", "", "1.39")}</div>')
    return f'<div class="ph">{top}<div class="main" style="overflow:hidden">{body}</div>{NAV("day").replace(icon("day") + "</span>", icon("day") + cnt + "</span>")}</div>'
WEB_DAY = f'<div class="ph"><img style="width:360px;display:block" src="data:image/png;base64,{base64.b64encode(open(OUT+"/web-day.png", "rb").read()).decode()}"></div>'
shoot("d1-day", [("Website today", WEB_DAY), ("Light pass", day())])

def dayfull():
    k = lambda g, t: f'<span style="display:flex;align-items:center;gap:6px">{g}{t}</span>'; sv = lambda b: f'<svg width="16" height="16">{b}</svg>'
    pat = sv(f'<g fill="none" stroke="{INK}" stroke-width="1.6" stroke-linecap="round"><path d="M1 13H15"/><circle cx="3.500" cy="9" r="1.5"/><circle cx="8" cy="7" r="1.5"/><circle cx="12.500" cy="3.500" r="1.5"/></g>')
    key = "".join((k(icon("drop", 16, MEAL, 2), "Meal"), k(icon("corr", 16, INK, 2), "Correction"), k(pat, "Pattern"), k(sv(f'<rect x="2" y="1" width="5" height="7" fill="#a49c90"/><rect x="9" y="8" width="5" height="7" fill="#6b6259"/>'), "Basal"),
        k(sv(f'<path d="M0 8H16" stroke="{META}" stroke-width="1.5" stroke-dasharray="3 3"/>'), "Pump profile"), k(sv(f'<rect x="4" y="1" width="8" height="14" fill="url(#ht360)" stroke="{INK}"/>'), "Suspend"), k(icon("moon", 15, META), "Sleep")))
    row = lambda t, g, n, c, u: f'<div style="display:flex;align-items:center;height:48px;border-bottom:1px solid {RULE};font-size:15px"><span style="width:80px;color:{META}">{t}</span>{g}<span style="flex:1;margin-left:10px">{n}</span><span style="color:{META};margin-right:16px">{c}</span>' + (f'<b style="font-weight:600">{u} <span style="font-weight:400;color:{META}">U</span></b>' if u else "") + '</div>'
    m, c = icon("drop", 18, MEAL, 2), icon("corr", 18, INK, 2)
    log = row("6:55 AM", m, "Meal", "13 g", "1.86") + row("8:20 AM", c, "Correction", "", "1.30") + row("10:20 AM", c, "Correction", "", "1.39") + row("1:10 PM", pat, "Late bolus", "", "") + row("1:12 PM", m, "Meal", "45 g", "6.40") + row("2:50 PM", m, "Meal", "20 g", "2.85")
    return (f'<div class="ph"><div class="sb"><span>2:30</span><span>100%</span></div><div class="bar"><span>Sun 25 May</span><div class="ib">{icon("x", 24, INK)}</div></div><div style="padding:4px 20px 0;flex:none">{daychart(320, 360)}'
        f'<div style="display:flex;flex-wrap:wrap;gap:6px 14px;font-size:13px;color:#cfc8bd;margin-top:8px;padding-bottom:14px">{key}</div></div><div style="flex:1;min-height:0;overflow:hidden;background:{SURF};border-radius:20px 20px 0 0;padding:4px 20px 0">{log}</div></div>')
shoot("d2-full", [("Day, with a button on the chart", day()), ("Opened up", dayfull())])
def mealchart(w=288, h=150):
    x1 = w-28; y0, y1 = 6, h-26; X = lambda m: 2+(x1-2)*(m+30)/270; Y = lambda g: y1-(g-55)/205*(y1-y0); ms = range(-30, 241, 15); bump = lambda m, c, s: math.exp(-((m-c)/s)**2)
    pat = [140+90*bump(m, 95, 68)+14*bump(m, 220, 60) for m in ms]; typ = [124+36*bump(m, 125, 75) for m in ms]
    def band(v, d, c, o):
        up = [(X(m), Y(g+d)) for m, g in zip(ms, v)]; dn = [(X(m), Y(g-d)) for m, g in zip(ms, v)][::-1]
        return f'<path d="{smooth(up)}L{smooth(dn)[1:]}Z" fill="{c}" opacity="{o}"/>'
    line = lambda v, c: f'<path d="{smooth([(X(m), Y(g)) for m, g in zip(ms, v)])}" fill="none" stroke="{c}" stroke-width="3" stroke-linecap="round"/>'
    return (f'<svg width="{w}" height="{h}" style="display:block">' + "".join(f'<path d="M0 {Y(g)}H{x1+4}" stroke="#7ec476" stroke-opacity=".6" stroke-width="1.5" stroke-dasharray="1 6" stroke-linecap="round"/><text x="{w}" y="{Y(g)+4}" text-anchor="end" font-size="12" fill="{META}">{g}</text>' for g in (180, 70))
        + band(typ, 22, "#a49c90", .2) + band(pat, 24, HIGH, .2) + line(typ, "#a49c90") + line(pat, HIGH) + "".join(f'<text x="{X(m)}" y="{h-6}" text-anchor="middle" font-size="12" fill="{META}">{t}</text>' for m, t in ((0, "Meal"), (60, "1h"), (120, "2h"), (180, "3h"), (232, "4h"))) + '</svg>')
UPT, DNT = "M4.5 0L9 8H0Z", "M0 0H9L4.5 8Z"
def queue():
    top = f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar">Insights<div class="ib">{icon("gear")}</div></div>'
    key = lambda c, t: f'<span style="display:flex;align-items:center;gap:6px"><span style="width:14px;height:3px;border-radius:2px;background:{c}"></span>{t}</span>'
    watch = (f'<div style="background:{SURF};border-radius:16px;padding:13px 14px 14px 16px;flex:none;margin-top:4px"><div style="display:flex;align-items:center"><span style="font-size:17px;font-weight:500;flex:1">Basal <span style="color:{META};font-weight:400">2 to 5 AM</span></span><span style="font-size:13px;font-weight:500;color:{AMBER}">Day 6 of 14</span><span style="margin-left:8px;display:flex">{icon("next", 18, META, 2)}</span></div>'
        f'<div style="display:flex;align-items:baseline;gap:8px;margin-top:4px;font-size:22px;font-weight:600"><span style="color:{META};font-weight:400">1.80</span><span style="color:{META};font-weight:400;font-size:17px">→</span>1.00 <span style="font-size:15px;font-weight:400;color:{META}">U/h</span></div><div style="height:4px;border-radius:2px;background:{RULE};margin-top:10px"><div style="width:43%;height:4px;border-radius:2px;background:{AMBER}"></div></div></div>')
    first = (f'<div style="background:{SURF};border-radius:16px;padding:14px 16px 14px;flex:none;margin-top:12px"><div style="font-size:20px;font-weight:600;display:flex;justify-content:space-between;align-items:center">Highs after meals<span style="display:flex;transform:rotate(180deg)">{icon("down", 18, META, 2)}</span></div><div style="display:flex;justify-content:space-between;align-items:baseline;margin-top:4px"><span style="font-size:15px;color:{META}"><b style="font-size:28px;font-weight:600;color:{INK}">43</b> of 137 meals</span><span style="font-size:15px;color:{META}">Peak <b style="font-size:20px;font-weight:600;color:{INK}">231</b></span></div>'
        f'<div style="margin-top:10px">{mealchart()}</div><div style="display:flex;gap:16px;font-size:13px;color:#cfc8bd;margin-top:6px">{key(HIGH, "Pattern")}{key("#a49c90", "Typical")}</div></div>')
    tri = lambda up: f'<svg width="9" height="8" style="margin-right:5px"><path d="{UPT if up else DNT}" fill="#e07a70"/></svg>'
    row = lambda n, c, l, v: f'<div style="display:flex;align-items:center;height:60px;border-bottom:1px solid {RULE};flex:none"><div style="flex:1"><div style="font-size:17px;font-weight:500">{n}</div><div style="font-size:13px;color:{META};margin-top:2px">{c}</div></div><div style="text-align:right;margin-right:8px;font-size:13px;color:{META}">{l}<div style="font-size:17px;font-weight:600;color:#e07a70">{v}</div></div>{icon("down", 18, META, 2)}</div>'
    return f'<div class="ph">{top}<div class="main" style="overflow:hidden">{watch}{first}<div style="margin-top:4px">{row("Highs after treating lows", "8 of 25 lows", "Peak", tri(True)+"83")}{row("Lows after meals", "6 of 137 meals", "Nadir", tri(False)+"68")}{row("Lows after correcting highs", "2 of 25 lows", "", "")}</div></div>{NAV("insights").replace(icon("day") + "</span>", icon("day") + CNT + "</span>")}</div>'
web = lambda n: f'<div class="ph"><img style="width:360px;display:block" src="data:image/png;base64,{base64.b64encode(open(OUT+"/"+n, "rb").read()).decode()}"></div>'
shoot("u1-queue", [("Website today", web("web-queue-default.png")), ("Light pass, with Changes folded in", queue())])
def arrowed(a, b, size=34): return f'<div style="display:flex;align-items:baseline;gap:10px;font-size:{size}px;font-weight:600;line-height:1.2"><span style="color:{META};font-weight:400">{a}</span><span style="color:{META};font-weight:400;font-size:{size*.65:.0f}px">→</span>{b} <span style="font-size:17px;font-weight:400;color:{META}">U/h</span></div>'
def setting():
    X = lambda v: 6+276*v/2.4; random.seed(2); pts = [.12,.2,.2,.31,.45,.58,.7,.82,.9,.96,.96,1.3,1.36,1.5,1.62,1.7,1.78,1.95,2.05,2.05,2.12,2.3]; seen = {}
    dots = "".join(f'<circle cx="{X(v)}" cy="{58-11*seen.setdefault(v, 0)}" r="4" fill="{INK if .79 <= v <= 1.51 else "#7d746a"}"/>' + (seen.update({v: seen[v]+1}) or "") for v in pts)
    plot = (f'<svg width="288" height="92" style="display:block"><rect x="{X(.79)}" y="34" width="{X(1.51)-X(.79)}" height="34" rx="6" fill="{BLUE}" opacity=".2"/><path d="M{X(.96)} 24V68" stroke="{BLUE}" stroke-width="2"/><path d="M{X(1.8)} 24V68" stroke="{META}" stroke-width="1.5" stroke-dasharray="2 4"/><text x="{X(.96)}" y="16" text-anchor="middle" font-size="13" font-weight="500" fill="{BLUE}">Estimate</text><text x="{X(1.8)}" y="16" text-anchor="middle" font-size="13" fill="{META}">Current</text>{dots}<path d="M0 68H288" stroke="{RULE}"/>'
        + "".join(f'<text x="{X(v)}" y="86" text-anchor="middle" font-size="12" fill="{META}">{v}</text>' for v in (0, 1, 2)) + '</svg>')
    cell = lambda n, v: f'<div><div style="font-size:12px;color:{META}">{n}</div><div style="font-size:17px;font-weight:600;margin-top:2px;white-space:nowrap">{v}</div></div>'
    card = (f'<div style="background:{SURF};border-radius:16px;padding:14px 16px 16px;flex:none;margin-top:4px"><div style="display:flex;align-items:center;font-size:20px;font-weight:600"><span style="flex:1">Basal <span style="color:{META};font-weight:400">4 to 7:30 AM</span></span><span style="display:flex;transform:rotate(180deg)">{icon("down", 18, META, 2)}</span></div><div style="margin-top:6px">{arrowed("1.80", "1.44")}</div>'
        f'<div style="margin-top:14px">{plot}</div><div style="display:flex;justify-content:space-between;margin:12px 0 16px">{cell("Estimate", "0.96")}{cell("Range", "0.79 to 1.51")}{cell("Nights", "25")}</div><div class="btn p">Done</div></div>')
    q = queue(); rows = q[q.index('<div style="margin-top:4px"><div style="display:flex;align-items:center;height:60px'):]; first = rows[len('<div style="margin-top:4px">'):].split('<div style="display:flex;align-items:center;height:60px')[1].replace("Highs after treating lows", "Highs after meals").replace("8 of 25 lows", "41 of 136 meals").replace("</svg>83", "</svg>63")
    rows = rows.replace('<div style="margin-top:4px">', '<div style="margin-top:4px"><div style="display:flex;align-items:center;height:60px' + first, 1)
    return q[:q.index('<div class="main"')] + f'<div class="main" style="overflow:hidden">{card}{rows}'
def change():
    w, h, x1 = 288, 158, 260; X = lambda t: 2+(x1-2)*(t-2)/3; Y = lambda g: 132-(g-60)/140*126; ts = [2+i*.25 for i in range(13)]
    A = [142,138,134,128,122,118,114,108,102,96,92,88,86]; B = [114,116,113,114,116,119,117,122,132,128,126,125,130]
    P = lambda v, d=0: smooth([(X(t), Y(g+d)) for t, g in zip(ts, v)]); band = lambda v, c: f'<path d="{P(v, 20)}L{smooth([(X(t), Y(g-20)) for t, g in zip(ts, v)][::-1])[1:]}Z" fill="{c}" opacity=".18"/>'
    ch = (f'<svg width="{w}" height="{h}" style="display:block">' + "".join(f'<path d="M0 {Y(g)}H{x1+4}" stroke="#7ec476" stroke-opacity=".6" stroke-width="1.5" stroke-dasharray="1 6" stroke-linecap="round"/><text x="{w}" y="{Y(g)+4}" text-anchor="end" font-size="12" fill="{META}">{g}</text>' for g in (180, 70))
        + band(A, "#a49c90") + band(B, BLUE) + f'<path d="{P(A)}" fill="none" stroke="#cfc8bd" stroke-width="3" stroke-linecap="round"/><path d="{P(B)}" fill="none" stroke="{BLUE}" stroke-width="3" stroke-linecap="round"/>' + "".join(f'<text x="{X(t)}" y="{h-6}" text-anchor="{a}" font-size="12" fill="{META}">{t} AM</text>' for t, a in ((2, "start"), (3, "middle"), (4, "middle"), (5, "middle"))) + '</svg>')
    key = lambda c, t, n: f'<span style="display:flex;align-items:center;gap:6px"><span style="width:14px;height:3px;border-radius:2px;background:{c}"></span>{t} <span style="color:{META}">{n} nights</span></span>'
    good = "#7fb78a"; row = lambda n, a, b, up, d, last=False: f'<div style="display:flex;align-items:center;height:46px;font-size:15px;{"" if last else f"border-bottom:1px solid {RULE}"}"><span style="flex:1">{n}</span><span style="color:{META};width:52px;text-align:right">{a}</span><span style="color:{META};width:30px;text-align:center">→</span><b style="font-size:17px;font-weight:600;width:62px">{b} <span style="font-size:13px;font-weight:400;color:{META}">%</span></b><span style="color:{good};font-weight:500;width:52px;text-align:right"><svg width="9" height="8" style="margin-right:4px"><path d="{UPT if up else DNT}" fill="{good}"/></svg>{d}</span></div>'
    mean = re.sub(r' <span style="font-size:13px[^>]*>%</span>', '', row("Mean", "115", "123", True, "8", True)).replace(good, "#e07a70")
    head = f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar" style="padding-left:4px;justify-content:flex-start;gap:4px"><div class="ib">{icon("back", 24, INK)}</div><span>Basal <span style="color:{META};font-weight:400">2 to 5 AM</span></span></div>'
    body = (f'<div style="display:flex;align-items:baseline;justify-content:space-between;margin-top:4px">{arrowed("1.80", "1.00", 28)}<span style="font-size:15px;font-weight:500;color:{AMBER}">Day 6 of 14</span></div><div style="height:4px;border-radius:2px;background:{RULE};margin-top:12px;flex:none"><div style="width:43%;height:4px;border-radius:2px;background:{AMBER}"></div></div>'
        f'<div style="background:{SURF};border-radius:16px;padding:14px 16px;margin-top:16px;flex:none"><div style="font-size:17px;font-weight:500;margin-bottom:8px">Glucose</div>{ch}<div style="display:flex;gap:16px;font-size:13px;color:#cfc8bd;margin-top:6px">{key("#cfc8bd", "Before", 55)}{key(BLUE, "After", 5)}</div></div>'
        f'<div style="background:{SURF};border-radius:16px;padding:2px 16px;margin-top:12px;flex:none">{row("In range", "91.6", "98.3", True, "6.7")}{row("Below 70", "5.8", "1.7", False, "4.1")}{row("Above 180", "2.6", "0.0", False, "2.6")}{mean}</div><div class="btn" style="flex:none;background:{RAIL};margin-top:12px">End Trial</div>')
    return f'<div class="ph">{head}<div class="main" style="overflow:hidden">{body}</div>{NAV("insights").replace(icon("day") + "</span>", icon("day") + CNT + "</span>")}</div>'
shoot("u2-open", [("A setting suggestion, open", setting()), ("The change you're watching", change())])
def overview():
    GOOD, BAD = "#7fb78a", "#e07a70"
    dl = lambda up, v, ok: f'<span style="font-size:13px;font-weight:500;color:{GOOD if ok else BAD};white-space:nowrap"><svg width="9" height="8" style="margin-right:4px"><path d="{UPT if up else DNT}" fill="{GOOD if ok else BAD}"/></svg>{v}</span>'
    z = [("Below 54", "1.0", "#cc3d44"), ("54 to 69", "1.6", LOW), ("70 to 180", "77.1", "#7ec476"), ("181 to 250", "18.8", HIGH), ("Over 250", "1.5", "#f08a3c")]
    bar = "".join(f'<span style="flex:{v};min-width:4px;background:{c};border-radius:3px"></span>' for _, v, c in z)
    leg = "".join(f'<div><div style="display:flex;align-items:center;gap:4px;font-size:12px;color:{META};white-space:nowrap"><span style="width:8px;height:8px;border-radius:2px;background:{c}"></span>{n}</div><div style="font-size:15px;font-weight:600;margin-top:2px">{v}<span style="font-size:12px;font-weight:400;color:{META}"> %</span></div></div>' for n, v, c in (("<54", "1.0", "#cc3d44"), ("54–69", "1.6", LOW), ("181–250", "18.8", HIGH), (">250", "1.5", "#f08a3c")))
    m = lambda n, v, u, d: f'<div style="flex:1;text-align:center"><div style="font-size:12px;color:{META}">{n}</div><div style="font-size:20px;font-weight:600;margin:3px 0 2px;white-space:nowrap">{v}<span style="font-size:13px;font-weight:400;color:{META}"> {u}</span></div>{d}</div>'
    w, h, x1 = 288, 170, 260; X = lambda t: (x1)*t/24; Y = lambda g: h-30-(g-50)/210*(h-38)
    K = [(0,132),(3,108),(5.5,96),(8,120),(10,158),(12,146),(14.8,196),(16.5,164),(18.3,118),(20.2,178),(22.4,134),(24,132)]
    def val(t):
        for (a, u), (b, v) in zip(K, K[1:]):
            if a <= t <= b: f = (t-a)/(b-a); f = f*f*(3-2*f); return u+(v-u)*f
    ts = [i/2 for i in range(49)]; band = lambda up, dn, o: f'<path d="{smooth([(X(t), Y(min(258, val(t)+up+(val(t)-90)*.16))) for t in ts])}L{smooth([(X(t), Y(val(t)-dn)) for t in ts][::-1])[1:]}Z" fill="url(#op)" opacity="{o}"/>'
    s = lambda g, c: f'<stop offset="{(Y(g)-Y(258))/(Y(50)-Y(258)):.3f}" stop-color="{c}"/>'
    prof = (f'<svg width="{w}" height="{h}" style="display:block"><defs><linearGradient id="op" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="{Y(258)}" y2="{Y(50)}">{s(181,HIGH)}{s(179,"#7ec476")}{s(71,"#7ec476")}{s(69,LOW)}</linearGradient></defs>{band(46, 36, .25)}{band(20, 17, .4)}'
        + "".join(f'<path d="M0 {Y(g)}H{x1+4}" stroke="#7ec476" stroke-opacity=".6" stroke-width="1.5" stroke-dasharray="1 6" stroke-linecap="round"/><text x="{w}" y="{Y(g)+4}" text-anchor="end" font-size="12" fill="{META}">{g}</text>' for g in (180, 70))
        + f'<path d="{smooth([(X(t), Y(val(t))) for t in ts])}" fill="none" stroke="{INK}" stroke-width="3" stroke-linecap="round"/>' + "".join(f'<text x="{X(t)}" y="{h-6}" text-anchor="{a}" font-size="12" fill="{META}">{l}</text>' for t, l, a in ((0, "12 AM", "start"), (6, "6 AM", "middle"), (12, "12 PM", "middle"), (18, "6 PM", "middle"), (24, "12 AM", "middle"))) + '</svg>')
    card = lambda b, mt=12: f'<div style="background:{SURF};border-radius:16px;padding:14px 16px;margin-top:{mt}px;flex:none">{b}</div>'
    body = (f'<div class="seg" style="margin-top:4px;flex:none"><b class="on">14 days</b><b>30 days</b><b>90 days</b></div>'
        + card(f'<div style="display:flex;align-items:baseline"><span style="font-size:15px;color:{META};flex:1">In range</span><span style="font-size:13px;color:{META}">11 to 25 May</span></div><div style="display:flex;align-items:baseline;gap:10px;margin-top:2px"><span style="font-size:44px;font-weight:600;letter-spacing:-.02em;line-height:50px">77.1<span style="font-size:20px;font-weight:400;color:{META};letter-spacing:0"> %</span></span>{dl(True, "5.2", True)}</div><div style="display:flex;gap:2px;height:12px;margin:10px 0 12px">{bar}</div><div style="display:flex;justify-content:space-between">{leg}</div>')
        + card(f'<div style="display:flex">{m("Mean", "144", "", dl(False, "12", True))}{m("GMI", "6.7", "%", dl(False, "0.3", True))}{m("CV", "31.2", "%", dl(True, "1.0", False))}</div><div style="display:flex;padding-top:12px;margin-top:12px;border-top:1px solid {RULE}">{m("Below 70", "2.6", "%", dl(True, "0.8", False))}{m("Above 180", "20.3", "%", dl(False, "6.0", True))}</div>')
        + card(f'<div style="font-size:17px;font-weight:500;margin-bottom:8px">Glucose profile</div>{prof}') + card('<div style="font-size:17px;font-weight:500">Basal estimate</div>'))
    return BAR("Overview").join(('<div class="ph">', '')) + f'<div class="main" style="overflow:hidden">{body}</div>{NAV("overview").replace(icon("day") + "</span>", icon("day") + CNT + "</span>")}</div>'
shoot("o1-overview", [("Website today", web("web-overview-default.png")), ("Light pass", overview())])
I["batt"] = '<rect x="2" y="7" width="17" height="10" rx="2.500"/><path d="M22 11v2"/>'; I["vial"] = '<path d="M8 3h8M9 3v4l-2 3v9a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2v-9l-2-3V3M7 14h10"/>'; I["warn"] = '<path d="M12 4L2.500 20h19zM12 10v4M12 17v.1"/>'
def pump(alert):
    meter = lambda ic, n, v, u, pc, c: f'<div style="flex:1;background:{SURF};border-radius:16px;padding:14px 16px 16px"><div style="display:flex;align-items:center;gap:6px;font-size:13px;color:{META}">{icon(ic, 18, META)}{n}</div><div style="font-size:34px;font-weight:600;line-height:40px;margin-top:6px;color:{c or INK}">{v}<span style="font-size:17px;font-weight:400;color:{META}"> {u}</span></div><div style="height:6px;border-radius:3px;background:{RULE};margin-top:10px"><div style="width:{pc}%;height:6px;border-radius:3px;background:{c or BLUE}"></div></div></div>'
    row = lambda n, v, last=False, go=False: f'<div style="display:flex;align-items:center;height:50px;font-size:17px;{"" if last else f"border-bottom:1px solid {RULE}"}"><span style="flex:1">{n}</span><span style="color:{META};font-size:15px">{v}</span>{"<span style=margin-left:8px;display:flex>"+icon("next", 18, META, 2)+"</span>" if go else ""}</div>'
    seg = lambda t, b, c, f, last=False: f'<div style="display:flex;align-items:center;height:38px;font-size:15px;{"" if last else f"border-bottom:1px solid {RULE}"}"><span style="width:84px;color:{META}">{t}</span><span style="flex:1;font-weight:600">{b}</span><span style="flex:1">{c}</span><span style="width:64px;text-align:right">{f}</span></div>'
    top = f'<div style="display:flex;align-items:center;gap:12px;background:{SURF};border-radius:16px;height:60px;padding:0 16px;margin-top:4px;flex:none;font-size:17px;font-weight:500;color:{AMBER}">{icon("warn", 24, AMBER, 2)}<span style="flex:1">Low insulin</span><span style="font-size:13px;color:{META};font-weight:400">2:10 PM</span></div>' if alert else ""
    body = (f'{top}<div style="display:flex;gap:12px;margin-top:{12 if alert else 4}px;flex:none">{meter("vial", "Insulin left", "18" if alert else "142", "U", 6 if alert else 47, AMBER if alert else "")}{meter("batt", "Battery", "78", "%", 78, "")}</div>'
        f'<div style="background:{SURF};border-radius:16px;padding:0 16px;margin-top:12px;flex:none">{row("Control-IQ", "On")}{row("Site and cartridge", "2 days ago")}{row("Sensor", "6 days left", True)}</div>'
        f'<div style="background:{SURF};border-radius:16px;padding:14px 16px 4px;margin-top:12px;flex:none"><div style="display:flex;align-items:baseline"><span style="font-size:17px;font-weight:500;flex:1">Weekday</span><span style="font-size:13px;color:{META}">Active profile</span></div><div style="display:flex;font-size:12px;color:{META};margin-top:10px"><span style="width:84px"></span><span style="flex:1">Basal</span><span style="flex:1">Carb ratio</span><span style="width:64px;text-align:right">Correction</span></div>{seg("12 AM", "0.80", "1:10", "1:34")}{seg("4 AM", "1.80", "1:8", "1:30")}{seg("7:30 AM", "0.95", "1:10", "1:34", True)}</div>'
        f'<div style="background:{SURF};border-radius:16px;padding:0 16px;margin-top:12px;flex:none">{row("Connection", "Connected", True, True)}</div>')
    return BAR("Pump").join(('<div class="ph">', '')) + f'<div class="main" style="overflow:hidden">{body}</div>{NAV("pump", alert).replace(icon("day") + "</span>", icon("day") + CNT + "</span>")}</div>'
shoot("m1-pump", [("Pump", pump(False)), ("With an alert", pump(True))])
def overview2():
    h = overview(); GOOD, BAD = "#7fb78a", "#e07a70"
    dl = lambda up, v, ok: f'<span style="font-size:13px;font-weight:500;color:{GOOD if ok else BAD}"><svg width="9" height="8" style="margin-right:4px"><path d="{UPT if up else DNT}" fill="{GOOD if ok else BAD}"/></svg>{v}</span>'
    sub = lambda c, n, v: f'<div style="display:flex;align-items:center;font-size:13px;height:24px"><span style="width:8px;height:8px;border-radius:2px;background:{c};margin-right:6px"></span><span style="flex:1;color:{META}">{n}</span><span style="font-weight:500">{v}<span style="color:{META};font-weight:400"> %</span></span></div>'
    side = lambda n, v, d, a, b, st: f'<div style="flex:1;{st}"><div style="font-size:13px;color:{META}">{n}</div><div style="display:flex;align-items:baseline;gap:8px;margin:2px 0 6px"><span style="font-size:22px;font-weight:600">{v}<span style="font-size:13px;font-weight:400;color:{META}"> %</span></span>{d}</div>{sub(*a)}{sub(*b)}</div>'
    two = '<div style="display:flex">' + side("Below 70", "2.6", dl(True, "0.8", False), (LOW, "54–69", "1.6"), ("#cc3d44", "<54", "1.0"), f"padding-right:14px;border-right:1px solid {RULE}") + side("Above 180", "20.3", dl(False, "6.0", True), (HIGH, "181–250", "18.8"), ("#f08a3c", ">250", "1.5"), "padding-left:14px") + '</div>'
    a = h.index('<div style="display:flex;justify-content:space-between"><div><div style="display:flex;align-items:center;gap:4px'); b = h.index(f'<div style="background:{SURF};border-radius:16px;padding:14px 16px;margin-top:12px;flex:none"><div style="display:flex"><div style="flex:1;text-align:center')
    h = h[:a] + two + '</div>' + h[b:]
    c = h.index('<div style="display:flex;padding-top:12px;margin-top:12px'); d = h.index(f'<div style="background:{SURF}', c)
    return h[:c] + '</div>' + h[d:]
shoot("o3-overview", [("Overview", overview())])
shoot("o4-overview", [("What I just sent", overview()), ("In the In range block", overview2())])
def settings(bad=False):
    row = lambda n, v, c=META, last=False: f'<div style="display:flex;align-items:center;height:60px;font-size:17px;{"" if last else f"border-bottom:1px solid {RULE}"}"><span style="flex:1">{n}</span><span style="color:{c};font-size:15px;margin-right:8px">{v}</span>{icon("next", 18, META, 2)}</div>'
    card = lambda b, mt: f'<div style="background:{SURF};border-radius:16px;padding:0 14px 0 16px;margin-top:{mt}px;flex:none">{b}</div>'
    head = f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar" style="padding-left:4px;justify-content:flex-start;gap:4px"><div class="ib">{icon("back", 24, INK)}</div>Settings</div>'
    return (f'<div class="ph">{head}<div class="main">' + card(row("Dexcom", "3 min ago") + row("Watch", "Connected") + row("Tandem Source", "Not synced" if bad else "Synced 2:05 PM", AMBER if bad else META, True), 4) + card(row("Glossary", "") + row("Send a problem report", "", last=True), 12) + '</div></div>')
shoot("s1-settings", [("Settings", settings()), ("When something stops working", settings(True))])
I["ask"] = '<path d="M8.500 8.500a3.500 3.500 0 1 1 5 3.200c-1 .5-1.500 1.200-1.500 2.300M12 18v.1"/>'; I["bang"] = '<path d="M12 5v9M12 18.500v.1"/>'
def result(ic, c, big, small, sc, btn=None, bc=BLUE, bt=ONBLUE, size=48):
    b = f'<div class="btn" style="flex:none;width:100%;background:{bc};color:{bt};margin-top:24px">{btn}</div>' if btn else ""
    num = f'<div class="hero" style="font-size:{size}px;line-height:{size+8}px;margin-top:16px;{"letter-spacing:-.01em" if size < 40 else ""}">{big}</div>'
    return high()[:-6] + f'<div class="over"></div><div class="sheet2"><div class="hd"></div><div class="pad" style="padding:22px 20px {34 if btn else 56}px;display:flex;flex-direction:column;align-items:center"><div style="width:64px;height:64px;border-radius:32px;background:{c};display:grid;place-items:center">{icon(ic, 36, "#1a120c", 2.8)}</div>{num}<div style="font-size:17px;color:{sc};margin-top:4px">{small}</div>{b}</div></div></div>'
shoot("p13-trouble", [("The pump doesn't answer", result("ask", AMBER, "6.70 <u>U</u>", "No answer from pump", AMBER, "Check again")), ("You cancel it", result("x", LOW, "Bolus canceled", "1.25 U of 6.70 U delivered", META, size=28))])
def lowchart(w=320, h=118):
    K = [(0,104),(.5,92),(1,80),(1.5,69),(2,60),(2.3,72),(2.6,100),(3,134),(3.5,148),(4,150)]; y1 = h-24; X = lambda t: 2+(w-34)*t/4; Y = lambda g: y1-(g-48)/112*(y1-6); p = [(X(t), Y(g)) for t, g in K]; c = (Y(70)-Y(150))/(Y(48)-Y(150))
    return (f'<svg width="{w}" height="{h}" style="display:block;margin-top:12px"><defs><linearGradient id="lz" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="{Y(150)}" y2="{Y(48)}"><stop offset="{c-.01:.3f}" stop-color="{OK}"/><stop offset="{c+.01:.3f}" stop-color="{LOW}"/></linearGradient></defs>'
        f'<path d="M0 {Y(70)}H{w-28}" stroke="#7ec476" stroke-opacity=".6" stroke-width="1.5" stroke-dasharray="1 6" stroke-linecap="round"/><text x="{w}" y="{Y(70)+4}" text-anchor="end" font-size="12" fill="{META}">70</text><path d="{smooth(p)}" fill="none" stroke="url(#lz)" stroke-width="3" stroke-linecap="round"/><circle cx="{X(2)}" cy="{Y(60)}" r="5.500" fill="{SURF}" stroke="{LOW}" stroke-width="3"/>'
        + "".join(f'<text x="{X(t)}" y="{h-4}" text-anchor="{a}" font-size="12" fill="{META}">{l}</text>' for t, l, a in ((0, "8:35 PM", "start"), (2, "10:35 PM", "middle"), (4, "12:35 AM", "end"))) + '</svg>')
def lows(yes=False):
    base = bolus(); caret = re.search(r'<s .*?</s>', base).group(0).replace("height:26px", "height:30px").replace(BLUE, MEAL); kb = base[base.index('<div class="kb">'):-6]
    opt = lambda n, on=False: f'<div class="btn" style="height:52px;font-size:16px;background:{BLUE if on else RULE};color:{ONBLUE if on else INK}">{n}</div>'
    head = f'<h3 style="justify-content:space-between;display:flex;align-items:baseline"><span>Lows</span><span style="font-size:15px;font-weight:400;color:{META}">1 of 2</span></h3><div style="display:flex;justify-content:space-between;align-items:baseline;margin-top:8px"><span style="font-size:15px;color:{META}">Sat 24 May, 10:35 PM</span><span style="font-size:28px;font-weight:600;color:{LOW}">60</span></div>'
    ans = f'<div style="font-size:17px;font-weight:600;margin:14px 0 10px">Carbs</div><div style="display:flex;gap:8px">{opt("Yes", yes)}{opt("No")}{opt("False low")}</div>'
    tail = (f'<div style="display:flex;align-items:stretch;gap:12px;margin-top:12px"><div class="in on" style="border-color:{MEAL};flex:1"><b><span>15{caret}</span><u>g</u></b></div><div class="btn p" style="height:auto">Next</div></div>' if yes else f'<div style="height:48px;margin-top:8px;display:grid;place-items:center;font-size:16px;font-weight:600;color:{BLUE}">Not sure</div>')
    back = day().replace(f'<span style="color:{META}">1</span>{icon("next", 18, META, 2)}', f'<span style="color:{META}">2</span>{icon("next", 18, META, 2)}').replace(CNT, CNT.replace(">1<", ">2<"))
    return back[:-6] + f'<div class="over"></div><div class="sheet2"><div class="hd"></div><div class="pad">{head}{lowchart()}{ans}{tail}</div>{kb if yes else ""}</div></div>'
shoot("d3-lows", [("Tap Lows on Day", lows()), ("After Yes", lows(True))])
TITLE = lambda t, sub="": f'<div style="font-size:17px;font-weight:600;line-height:24px">{t}<span style="font-weight:400;color:{META}">{sub}</span></div>'
CARD = lambda b, mt=12: f'<div style="background:{SURF};border-radius:16px;padding:12px 16px 14px;margin-top:{mt}px;flex:none">{b}</div>'
KEY = lambda *k: f'<div style="display:flex;gap:16px;font-size:12px;color:{META};margin-top:8px">' + "".join(f'<span style="display:flex;align-items:center;gap:6px"><svg width="20" height="10">{s}</svg>{n}</span>' for n, s in k) + '</div>'
def basalcard(w=288, h=146):
    cur = [1.0]*10+[1.4]*12+[1.2]*10+[1.25]*10+[1.05]*6; est = [1.1,1.15,1.18,1.14,1.08,1.02,1.06,1,1,1,.73,.75,.86,1.12,1.38]+[1.4]*7+[1.2]*6+[1.39,1.71,1.2,1.2]+[1.25]*5+[1.18,1.14,1.18,1.25,1.25]+[1.05]*3+[.75,1.19,1.08]
    rng = {0:(1.05,1.18),1:(1.08,1.2),2:(1.05,1.24),3:(1.05,1.2),4:(1.02,1.14),5:(.93,1.18),6:(.94,1.16),7:(.86,1.04),8:(.76,1.02),9:(.82,1.02),10:(.56,.94),11:(.63,.85),12:(.65,.98),13:(.94,1.21),14:(1.3,1.4),29:(1.22,1.72),32:(1.12,1.26),33:(.73,1.25),34:(.77,1.25),35:(1.08,1.25),36:(1.2,1.26),37:(.93,1.24),38:(1.1,1.22),39:(.87,1.22),41:(1.24,1.33),42:(.8,1.05),43:(.66,1.05),44:(.67,1.05),45:(.53,1.05),46:(.98,1.22),47:(.95,1.24)}
    x1 = w-30; y1 = h-22; X = lambda i: x1*i/48; Y = lambda v: y1-(v-.4)/1.5*(y1-6); st = X(1)
    out = "".join(f'<path d="M0 {Y(v):.1f}H{x1}" stroke="{RULE}" stroke-width="1"/><text x="{w}" y="{Y(v)+4:.1f}" text-anchor="end" font-size="12" fill="{META}">{v}</text>' for v in (.5, 1.0, 1.5))
    out += "".join(f'<rect x="{X(i)+.6:.1f}" y="{Y(b):.1f}" width="{st-1.2:.1f}" height="{Y(a)-Y(b):.1f}" rx="1" fill="{BLUE}" opacity=".24"/>' for i, (a, b) in rng.items())
    d = f"M0 {Y(cur[0]):.1f}" + "".join(f"V{Y(v):.1f}H{X(i+1):.1f}" for i, v in enumerate(cur)); out += f'<path d="{d}" fill="none" stroke="{META}" stroke-width="1.2" stroke-dasharray="3 3"/>'
    out += "".join(f'<path d="M{X(i)+.5:.1f} {Y(v):.1f}h{st-1:.1f}" stroke="{BLUE}" stroke-width="2.2"/>' for i, v in enumerate(est))
    tri = lambda i, up, v: f'<path transform="translate({X(i)+st/2-4:.1f} {Y(v)-4:.1f})" d="{"M4 0L8 7H0Z" if up else "M0 0H8L4 7Z"}" fill="{BLUE}"/>'
    out += "".join(tri(i, True, 1.32) for i in range(4)) + "".join(tri(i, False, 1.54) for i in range(10, 14)) + tri(38, False, 1.4)
    out += "".join(f'<text x="{X(i)}" y="{h-5}" text-anchor="{a}" font-size="12" fill="{META}">{t}</text>' for i, t, a in ((0, "12 AM", "start"), (12, "6 AM", "middle"), (24, "12 PM", "middle"), (36, "6 PM", "middle"), (48, "12 AM", "middle")))
    key = KEY(("Current", f'<path d="M0 5H20" stroke="{META}" stroke-width="1.4" stroke-dasharray="3 3"/>'), ("Estimate", f'<path d="M0 5H20" stroke="{BLUE}" stroke-width="2.4"/>'), ("Range", f'<rect width="20" height="10" rx="2" fill="{BLUE}" opacity=".24"/>'))
    return CARD(f'<div style="display:flex;justify-content:space-between;align-items:baseline">{TITLE("Basal", " estimate")}<span style="font-size:12px;color:{META}">U/h</span></div><svg width="{w}" height="{h}" style="display:block;margin-top:4px">{out}</svg>{key}', 4)
def mealcard(w=288):
    R = [("&lt;25 g", -1, 20, 49, 80, 103, "#c3d6ee", 75, "110", "+32", 55), ("25–39 g", -2, 22, 64, 90, 118, "#a9c5ec", 123, "110", "+39", 74), ("40–59 g", 17, 31, 63, 110, 150, "#91b6e9", 63, "115", "+31", 40), ("60 g+", 50, 63, 68, 81, 103, BLUE, 6, "123", "+34", 3)]
    X = lambda v: 62+(w-70)*(v+10)/165; out = "".join(f'<path d="M{X(v):.1f} 0V80" stroke="{RULE}" stroke-width="1"/><text x="{X(v):.1f}" y="94" text-anchor="middle" font-size="12" fill="{META}">{"+" if v else ""}{v}</text>' for v in (0, 50, 100, 150))
    for i, (n, a, b, m, c, d, col, *_) in enumerate(R):
        y = 10+20*i; out += f'<text x="0" y="{y+4}" font-size="13" fill="{INK}">{n}</text><path d="M{X(a):.1f} {y}H{X(d):.1f}M{X(a):.1f} {y-4}v8M{X(d):.1f} {y-4}v8" stroke="{col}" stroke-width="1.5"/><path d="M{X(b):.1f} {y}H{X(c):.1f}" stroke="{col}" stroke-width="6" stroke-linecap="round"/><path d="M{X(m):.1f} {y-6}v12" stroke="{INK}" stroke-width="2.4"/>'
    key = KEY(("Median", f'<path d="M10 0V10" stroke="{INK}" stroke-width="2.4"/>'), ("Range", f'<path d="M3 5H17" stroke="{BLUE}" stroke-width="6" stroke-linecap="round"/>'), ("10–90%", f'<path d="M1 5H19M1 1v8M19 1v8" stroke="{BLUE}" stroke-width="1.5"/>'))
    g = "display:grid;grid-template-columns:1fr 62px 70px 62px;text-align:right"; sm = lambda t: f'<div style="font-size:12px;line-height:14px;color:{META}">{t}</div>'
    rows = "".join(f'<div style="{g};margin-top:6px;font-size:16px;line-height:19px"><div style="text-align:left">{r[0]}{sm(str(r[7])+" meals")}</div><b style="font-weight:600">+{r[3]}</b><div>{r[8]} <span style="font-size:12px;color:{META}">min</span></div><div>{r[9]}{sm(str(r[10])+" meals")}</div></div>' for r in R)
    return CARD(f'<div style="display:flex;justify-content:space-between;align-items:baseline">{TITLE("Climb by meal size")}<span style="font-size:12px;color:{META}">mg/dL</span></div><svg width="{w}" height="98" style="display:block;margin-top:6px;overflow:visible">{out}</svg>{key}<div style="{g};font-size:12px;color:{META};border-top:1px solid {RULE};margin-top:10px;padding-top:8px"><span></span><span>Climb</span><span>Peak at</span><span>At 3 h</span></div>{rows}')
def insulincards():
    ln = lambda n, p, v, u="U": f'<div style="display:flex;align-items:baseline;font-size:15px;line-height:24px"><span style="flex:1;color:#cfc8bd">{n}</span><span style="color:{META};width:48px;text-align:right">{p}%</span><span style="width:74px;text-align:right">{v}{f"<span style=color:{META};font-size:12px> {u}</span>" if u else ""}</span></div>'
    hd = lambda n, v, u="": f'<div style="display:flex;justify-content:space-between;align-items:baseline;line-height:32px"><span style="font-size:15px;font-weight:600">{n}</span><span style="font-size:22px;font-weight:600">{v}<span style="font-size:13px;font-weight:400;color:{META}"> {u}</span></span></div>'
    sh = lambda n: f'<div style="font-size:15px;font-weight:600;line-height:26px">{n}</div>'; hr = f'<div style="height:1px;background:{RULE};margin:7px 0"></div>'
    a = CARD(TITLE("Insulin summary") + hd("Average daily insulin", "58.47", "U") + ln("Basal", 47, "27.62") + ln("Bolus", 53, "30.85") + hr + hd("Average daily boluses", "9.2") + ln("Manual", 62, "5.7", "") + ln("Control-IQ", 38, "3.5", "") + hr + hd("Average daily carbs", "190", "g"), 4)
    b = CARD(TITLE("Bolus review", " daily average") + sh("Type") + ln("Food", 66, "20.38") + ln("Correction", 11, "3.25") + ln("Override", 10, "3.08") + ln("Control-IQ", 13, "4.14") + hr + sh("Delivery method") + ln("Standard", 84, "25.87") + ln("Extended", 2, "0.49") + ln("Quick", 1, "0.35") + ln("Control-IQ", 13, "4.14"))
    return a + b
def lower(b): return f'<div class="ph">{BAR("Overview")}<div class="main" style="overflow:hidden">{b}</div>{NAV("overview")}</div>'
shoot("o5-lower", [("Scroll down Overview", lower(basalcard() + mealcard())), ("Keep scrolling", lower(insulincards()))])
def month():
    D = [(28,0,2,85),(29,1,2,73),(30,1,0,99),(1,0,3,67),(2,1,3,85),(3,0,5,47),(4,0,4,78),(5,0,1,98),(6,0,3,60),(7,0,10,38),(8,1,9,61),(9,3,6,86),(10,1,2,82),(11,1,5,51),(12,2,8,74),(13,0,2,85),(14,0,3,84),(15,1,1,90),(16,0,1,91),(17,3,2,73),(18,1,4,72),(19,0,5,75),(20,1,4,59),(21,1,4,88),(22,0,5,69),(23,1,4,69),(24,1,4,84),(25,0,4,66)]
    rnd = random.Random(9); cw = 48; Y = lambda g: 30-(g-50)/210*28; wk = ""
    tr = lambda p, c: f'<svg width="8" height="7" style="margin-right:1px"><path d="{p}" fill="{c}"/></svg>'
    for r in range(5):
        days = D[r*7:r*7+7]; pts = []
        for i, (_, lo, hi, tir) in enumerate(days):
            for j in range(8):
                g = 118 + rnd.random()*34 + (70 if hi and j in (3, 6) else 0)*(1-tir/100+.35) - (62 if lo and j == 5 else 0); pts.append((cw*(i+j/8), Y(max(54, min(250, g)))))
        s = lambda g, c: f'<stop offset="{(Y(g)-Y(260))/(Y(50)-Y(260)):.3f}" stop-color="{c}"/>'
        line = f'<path d="{smooth(pts)}" fill="none" stroke="url(#mo)" stroke-width="1.8" stroke-linecap="round"/>' if pts else ""
        svg = f'<svg width="336" height="34" style="position:absolute;left:0;top:26px"><defs><linearGradient id="mo" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="{Y(260)}" y2="{Y(50)}">{s(182,HIGH)}{s(178,OK)}{s(72,OK)}{s(68,LOW)}</linearGradient></defs><rect y="{Y(180)}" width="336" height="{Y(70)-Y(180)}" fill="{OK}" opacity=".1"/>{line}</svg>'
        cells = ""
        for i in range(7):
            if i < len(days):
                d, lo, hi, t = days[i]; on = d == 25 and r == 3
                cnt = (f'<span style="white-space:nowrap">{tr(DNT, LOW)}{lo}</span>' if lo else "") + (f'<span style="white-space:nowrap">{tr(UPT, HIGH)}{hi}</span>' if hi else "")
                cells += f'<div style="width:{cw}px;height:94px;padding-top:4px;text-align:center;border-radius:12px;{"background:#33465f;" if on else ""}"><div style="font-size:14px;font-weight:600;color:{INK if r or i > 2 else META}">{d}</div><div style="display:flex;justify-content:center;gap:4px;margin-top:38px;height:15px;font-size:12px;line-height:15px;letter-spacing:-.02em;color:{META}">{cnt}</div><div style="font-size:13px;font-weight:600">{t}<span style="font-weight:400;color:{META};font-size:11px">%</span></div></div>'
            else: cells += f'<div style="width:{cw}px;height:34px;padding-top:4px;text-align:center;font-size:14px;color:#6b6259">{[26,27,28,29,30,31,1][i]}</div>'
        wk += f'<div style="position:relative;display:flex;margin-top:{4 if r else 0}px">{cells}{svg if days else ""}</div>'
    arrow = lambda n, c: f'<div class="ib" style="width:48px;color:{c}">{icon(n, 20, c, 2)}</div>'; I["prev"] = '<path d="M15 5l-7 7 7 7"/>'
    head = f'<div style="display:flex;align-items:center;height:48px;padding-left:8px;font-size:17px;font-weight:600"><span style="flex:1">May</span>{arrow("prev", INK)}{arrow("next", "#6b6259")}</div><div style="display:flex;font-size:12px;color:{META};text-align:center;margin-bottom:4px">' + "".join(f'<span style="width:{cw}px">{n}</span>' for n in ("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")) + '</div>'
    h = day(); a = h.index('<div class="main"'); top = h[:a].replace('<path d="M6 9l6 6 6-6"/>', '<path d="M6 15l6-6 6 6"/>')
    return top.replace('class="bar"', 'class="bar" style="position:relative;z-index:2"') + h[a:-6] + f'<div class="over" style="top:88px"></div><div style="position:absolute;left:0;right:0;top:88px;background:{SURF};border-radius:0 0 28px 28px;padding:0 12px 14px;box-shadow:0 8px 30px #0008">{head}{wk}</div></div>'
web_month = f'<div class="ph"><img style="width:360px;display:block" src="data:image/png;base64,{base64.b64encode(open(OUT+"/web-month.png", "rb").read()).decode()}"></div>'
shoot("d4-month", [("Website today", web_month), ("On the phone", month())])
def month2(lines=True):
    h = month(); h = re.sub(r'<div style="display:flex;justify-content:center;gap:4px;margin-top:38px;height:15px.*?</div>', f'<div style="height:{38 if lines else 2}px"></div>', h)
    h = h.replace("height:94px", f"height:{80 if lines else 50}px").replace("margin-top:4px\">", f"margin-top:{10 if lines else 8}px\">")
    if not lines: h = re.sub(r'<svg width="336" height="34".*?</svg>', "", h, flags=re.S).replace("height:94px;padding-top:4px", "height:50px;padding-top:6px").replace('<div style="font-size:13px;font-weight:600">', f'<div style="font-size:13px;color:{META};margin-top:1px">').replace("font-size:14px;font-weight:600", "font-size:16px;font-weight:600")
    return h
shoot("d5-month", [("A: line and percentage", month2()), ("B: percentage only", month2(False))])
def weeks(bars=False, view="pct"):
    T = [85,73,99,67,85,47,78,98,60,38,61,86,82,51,74,85,84,90,91,73,72,75,59,88,69,69,84,66]; LO = {1,2,4,10,11,12,13,14,17,19,20,22,23,25,26}; N = [28,29,30]+list(range(1,26))
    rnd = random.Random(21); cw = 48; H = 76 if view == "line" else 58; Y = lambda g: 2+(290-g)/245*(H-4); G = []; g = 120
    for d, t in enumerate(T):
        bad = (100-t)/100; pk = [(rnd.uniform(7, 9.5), 45+190*bad*rnd.random()), (rnd.uniform(12, 14.5), 50+170*bad), (rnd.uniform(18, 20.5), 45+230*bad*rnd.uniform(.5, 1))]; dip = rnd.choice((3.5, 16.5, 22.8))
        for k in range(48):
            h = k/2; v = 108 + sum(a*math.exp(-((h-c)/1.5)**2) for c, a in pk) - (62*math.exp(-((h-dip)/.8)**2) if d in LO else 0) + rnd.uniform(-5, 5); g += (v-g)*.75; G.append(max(52, min(285, g)))
    s = lambda g, c: f'<stop offset="{(Y(g)-Y(290))/(Y(45)-Y(290)):.3f}" stop-color="{c}"/>'; out = ""
    for r in range(4):
        seg = G[r*336:r*336+337]; path = "M" + "L".join(f"{i*7*cw/336:.1f} {Y(v):.1f}" for i, v in enumerate(seg))
        svg = f'<svg width="336" height="{H}" style="display:block;position:relative"><defs><linearGradient id="wk" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="{Y(290)}" y2="{Y(45)}">{s(252,"#f08a3c")}{s(248,HIGH)}{s(182,HIGH)}{s(178,OK)}{s(72,OK)}{s(68,LOW)}</linearGradient></defs><rect y="{Y(180):.1f}" width="336" height="{Y(70)-Y(180):.1f}" fill="{OK}" opacity=".1"/><path d="{path}" fill="none" stroke="url(#wk)" stroke-width="1.8" stroke-linejoin="round" stroke-linecap="round"/></svg>'
        c = lambda f: '<div style="display:flex;position:relative">' + "".join(f'<div style="width:{cw}px;text-align:center">{f(r*7+i)}</div>' for i in range(7)) + '</div>'
        dates = c(lambda i: f'<span style="font-size:13px;line-height:20px;color:{INK if i == 27 else META};font-weight:{600 if i == 27 else 400}">{N[i]}{" May" if N[i] == 1 else ""}</span>')
        pct = c(lambda i: f'<div style="height:4px;margin:5px 6px 3px;border-radius:2px;background:{RULE}"><div style="height:4px;border-radius:2px;width:{T[i]}%;background:{OK}"></div></div>' if bars else f'<span style="font-size:13px;line-height:18px;font-weight:600;color:{OK}">{T[i]}%</span>')
        sel = f'<div style="position:absolute;right:0;top:-4px;bottom:-4px;width:{cw}px;border-radius:12px;background:#33465f"></div>' if r == 3 else ""
        out += f'<div style="position:relative;margin-top:{16 if r else 0}px">{sel}{dates}{svg}{"" if view == "line" else pct}</div>'
    if view == "days":
        out = ""; W = 220; D7 = ("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"); h2 = 44; Y2 = lambda g: 2+(290-g)/245*(h2-4)
        s2 = lambda g, c: f'<stop offset="{(Y2(g)-Y2(290))/(Y2(45)-Y2(290)):.3f}" stop-color="{c}"/>'
        for i in range(27, 17, -1):
            path = "M" + "L".join(f"{k*W/48:.1f} {Y2(v):.1f}" for k, v in enumerate(G[i*48:i*48+49])); on = i == 27
            out += f'<div style="display:flex;align-items:center;height:52px;padding:0 8px 0 12px;border-radius:12px;{"background:#33465f" if on else ""}"><span style="width:40px;font-size:14px;color:{INK if on else META}">{D7[i%7]}</span><span style="width:34px;font-size:17px;font-weight:600">{N[i]}</span><svg width="{W}" height="{h2}" style="margin-left:14px"><defs><linearGradient id="dd" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="{Y2(290)}" y2="{Y2(45)}">{s2(252,"#f08a3c")}{s2(248,HIGH)}{s2(182,HIGH)}{s2(178,OK)}{s2(72,OK)}{s2(68,LOW)}</linearGradient></defs><rect y="{Y2(180):.1f}" width="{W}" height="{Y2(70)-Y2(180):.1f}" fill="{OK}" opacity=".1"/><path d="{path}" fill="none" stroke="url(#dd)" stroke-width="2" stroke-linejoin="round"/></svg></div>'
        h = month(); a = h.index('<div style="display:flex;align-items:center;height:48px;padding-left:8px'); return h[:a] + f'<div style="height:8px"></div>{out}</div></div>'
    h = month(); a = h.index('<div style="display:flex;align-items:center;height:48px;padding-left:8px'); days = "".join(f'<span style="width:{cw}px">{n}</span>' for n in ("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"))
    return h[:a] + f'<div style="display:flex;font-size:12px;color:{META};text-align:center;padding:12px 0 10px;border-bottom:1px solid {RULE};margin-bottom:10px">{days}</div>{out}<div style="height:8px"></div></div></div>'
shoot("d6-weeks", [("A: percentage in green", weeks()), ("B: percentage as a bar", weeks(True))])
shoot("d7-views", [("A: weeks, one endless line", weeks(view="line")), ("B: a row for each day", weeks(view="days"))])
I["dn"] = '<path d="M7 7l10 10M17 8v9H8"/>'
def low():
    global V; keep = V; V = [62 + 84/(1+math.exp((i-24)/4.2)) + 5*math.sin(i/3.5)*(1-i/36) for i in range(37)]; V = [v + (62-V[-1])*i/36 for i, v in enumerate(V)]
    try:
        c = chart(320, 290); d = re.sub(r'(<circle cx="286" cy="[^"]*" r="10" fill=")#[0-9a-f]+(".*?stroke=")#[0-9a-f]+', lambda m: m.group(1)+LOW+m.group(2)+LOW, c)
        return now("dock", "", 290).replace(c, d).replace("142" + icon("up", 40, OK, 2.6), f'<span style="color:{LOW}">62</span>' + icon("dn", 40, LOW, 2.6)).replace("2.45 <u>U</u>", "1.15 <u>U</u>")
    finally: V = keep
def old():
    words = re.search(r'<span style="height:76px[^>]*>No reading</span>', noread()).group(0)
    global V; keep = V; V = [v + (142-V[32])*min(1, max(0, (i-23)/9))**1.5 for i, v in enumerate(V)]
    try: h = noread(32)
    finally: V = keep
    return h.replace(words, f'<span style="color:{META}">142</span>' + icon("up", 40, META, 2.6)).replace('<div class="ago">&nbsp;</div>', f'<div class="ago" style="color:{AMBER}">20 min ago</div>')
shoot("p14-low-old", [("Low", low()), ("Old reading", old())])
def pair(bad=False):
    base = bolus(); caret = re.search(r'<s .*?</s>', base).group(0).replace("height:26px", "height:28px"); kb = base[base.index('<div class="kb">'):-6]
    head = f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar" style="padding-left:4px;justify-content:flex-start;gap:4px"><div class="ib">{icon("back", 24, INK)}</div>Pair pump</div>'
    st = lambda n, t, last=False: f'<div style="display:flex;gap:14px;padding:13px 0;font-size:16px;line-height:22px;{"" if last else f"border-bottom:1px solid {RULE}"}"><span style="color:{BLUE};font-weight:600;width:10px">{n}</span><span>{t}</span></div>'
    steps = f'<div style="font-size:15px;color:{META};margin:2px 0 8px">On your pump</div><div style="background:{SURF};border-radius:16px;padding:2px 16px">' + st(1, "Options, Device Settings, Bluetooth Settings") + st(2, "Turn on Mobile Connection") + st(3, "Tap Pair Device", True) + '</div>'
    code = "" if bad else "417"; box = "".join(f'<div style="flex:1;height:60px;border-radius:12px;background:{RAIL};border:2px solid {BLUE if i == len(code) else RULE};display:grid;place-items:center;font-size:28px;font-weight:600">{code[i] if i < len(code) else (caret if i == len(code) else "")}</div>' for i in range(6))
    msg = f'<span style="color:{AMBER};font-weight:500">Code didn\'t work</span>' if bad else f'<span style="color:{META}">Code</span>'
    return f'<div class="ph">{head}<div class="main" style="overflow:hidden">{steps}<div style="font-size:15px;margin:20px 0 8px">{msg}</div><div style="display:flex;gap:8px">{box}</div><div style="height:48px;display:grid;place-items:center;margin-top:6px;font-size:15px;font-weight:600;color:{BLUE}">16-character code</div></div>{kb}</div>'
shoot("m2-pair", [("Pair pump", pair()), ("Wrong or expired code", pair(True))])
def before():
    head = f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar" style="padding-left:4px;justify-content:flex-start;gap:4px"><div class="ib">{icon("back", 24, INK)}</div>Before you pair</div>'
    def step(n, t, sub, btn=None, last=False):
        b = f'<div style="height:48px;padding:0 16px;border-radius:14px;background:{RULE};display:flex;align-items:center;font-size:15px;font-weight:600">{btn}</div>' if btn else ""
        return f'<div style="display:flex;align-items:center;gap:14px;padding:14px 0;{"" if last else f"border-bottom:1px solid {RULE}"}"><span style="color:{BLUE};font-weight:600;font-size:16px;width:10px;align-self:flex-start;line-height:22px">{n}</span><div style="flex:1"><div style="font-size:16px;font-weight:500;line-height:22px">{t}</div><div style="font-size:14px;line-height:20px;color:{META};margin-top:2px">{sub}</div></div>{b}</div>'
    grp = lambda t, b, mt=20: f'<div style="font-size:15px;color:{META};margin:{mt}px 0 8px">{t}</div><div style="background:{SURF};border-radius:16px;padding:0 16px">{b}</div>'
    body = grp("On your phone", step(1, "Stop the t:slim app", "Tap Force stop", "Open") + step(2, "Unpair the pump", "Bluetooth settings", "Open", True), 2) + grp("On your pump", step(3, "Tap Unpair Device", "Options, Device Settings, Bluetooth Settings", None, True))
    return f'<div class="ph">{head}<div class="main" style="overflow:hidden">{body}<div class="btn p" style="flex:none;margin-top:20px">Next</div></div></div>'
shoot("m3-before", [("First: clear the old pairing", before()), ("Then: the page you just approved", pair())])
def unsure():
    return high().replace(f'<div class="btn p">{icon("drop", 22)}Bolus</div>', '<div class="btn p">Check again</div>').replace("<i>Bolus 40m ago</i><b>3.15 <u>U</u></b>", f'<i style="color:{AMBER}">No answer</i><b>6.70 <u>U</u></b>')
shoot("p15-unsure", [("The pump doesn't answer", result("ask", AMBER, "6.70 <u>U</u>", "No answer from pump", AMBER, "Check again")), ("If you close that panel", unsure())])
def bolus_bg(kind):
    h = panel(1); lab = "<i>Blood sugar</i><b>212</b>"; assert lab in h; i = h.index('<div class="over">'); front = h[i:]
    if kind == "old":
        back = high().replace(f'<span style="color:{HIGH}">212</span>' + icon("up", 40, HIGH, 2.6), f'<span style="color:{META}">212</span>' + icon("up", 40, META, 2.6)).replace('<div class="ago">3 min ago</div>', f'<div class="ago" style="color:{AMBER}">20 min ago</div>')
        front = front.replace(lab, f'<i>Blood sugar</i><b style="white-space:nowrap">212<u style="font-size:14px;color:{AMBER};font-weight:500;margin-left:8px">20m ago</u></b>')
    else:
        back = amber(); front = front.replace(lab, f'<i>Blood sugar</i><b style="font-size:20px;font-weight:500;color:{AMBER}">No reading</b>').replace("6.70 <u>U</u>", "4.50 <u>U</u>")
    return back[:-6] + front
shoot("p16-bg", [("Old reading", bolus_bg("old")), ("No reading", bolus_bg("none"))])
def dexcom(state):
    head = f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar" style="padding-left:4px;justify-content:flex-start;gap:4px"><div class="ib">{icon("back", 24, INK)}</div>Dexcom</div>'
    field = lambda label, val, on=False, dots=False: f'<div style="font-size:15px;color:{META};margin:16px 0 8px">{label}</div><div style="height:56px;border-radius:12px;background:{RAIL};border:2px solid {BLUE if on else RULE};display:flex;align-items:center;padding:0 16px;font-size:17px;{"letter-spacing:3px" if dots else ""}">{val}</div>'
    row = lambda n, v, last=False: f'<div style="display:flex;align-items:center;height:60px;font-size:17px;{"" if last else f"border-bottom:1px solid {RULE}"}"><span style="flex:1">{n}</span><span style="color:{META};font-size:15px">{v}</span></div>'
    if state == "in":
        body = f'<div style="background:{SURF};border-radius:16px;padding:0 16px;margin-top:4px">' + row("Account", "pat.example") + row("Last reading", "3 min ago", True) + f'</div><div class="btn q" style="flex:none;margin-top:20px">Sign out</div>'
    else:
        bad = state == "bad"
        msg = f'<div style="color:{AMBER};font-weight:500;font-size:15px;margin-top:4px">Wrong password</div>' if bad else ""
        body = msg + field("Username", "pat.example") + field("Password", "" if bad else "•"*10, on=bad, dots=True) + f'<div class="btn p" style="flex:none;margin-top:24px">Sign in</div>'
    return f'<div class="ph">{head}<div class="main">{body}</div></div>'
shoot("dx1-dexcom", [("Signed out", dexcom("out")), ("Signed in", dexcom("in")), ("Password refused", dexcom("bad"))])
I["snooze"] = '<circle cx="12" cy="13" r="7"/><path d="M12 9.5V13l2.5 1.5M5 4.5L3 6.5M19 4.5l2 2"/>'
def more():
    """A proposal, not locked: the bottom of Insights, Previous, Snoozed, and the swipe to snooze."""
    nav = NAV("insights").replace(icon("day") + "</span>", icon("day") + CNT + "</span>")
    head = lambda t: f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar" style="padding-left:4px;justify-content:flex-start;gap:4px"><div class="ib">{icon("back", 24, INK)}</div><span>{t}</span></div>'
    tri = lambda up: f'<svg width="9" height="8" style="margin-right:5px"><path d="{UPT if up else DNT}" fill="#e07a70"/></svg>'
    def row(n, c, l="", v="", right=None, shift=0):
        side = right if right is not None else (f'<div style="text-align:right;margin-right:8px;font-size:13px;color:{META}">{l}<div style="font-size:17px;font-weight:600">{v}</div></div>{icon("down", 18, META, 2)}' if l else icon("down", 18, META, 2))
        body = f'<div style="display:flex;align-items:center;height:60px;border-bottom:1px solid {RULE};background:{CANVAS};transform:translateX({-shift}px)"><div style="flex:1"><div style="font-size:17px;font-weight:500">{n}</div><div style="font-size:13px;color:{META};margin-top:2px">{c}</div></div>{side}</div>'
        if not shift: return body
        return f'<div style="position:relative;flex:none"><div style="position:absolute;inset:0;background:{AMBER};display:flex;align-items:center;justify-content:flex-end;padding-right:18px;gap:8px;color:#1f1608;font-size:15px;font-weight:600">{icon("snooze", 22, "#1f1608", 2)}Snooze</div>{body}</div>'
    lv = lambda lvl, d, up: f'{lvl} <span style="font-size:15px;font-weight:500;color:#e07a70">{tri(up)}{d}</span>'
    links = (f'<div style="background:{SURF};border-radius:16px;margin-top:20px;flex:none">'
        + "".join(f'<div style="display:flex;align-items:center;height:60px;padding:0 14px 0 16px;{"border-top:1px solid " + RULE if i else ""}"><span style="flex:1;font-size:17px">{n}</span><span style="font-size:15px;color:{META};margin-right:8px">{v}</span>{icon("next", 18, META, 2)}</div>' for i, (n, v) in enumerate((("Previous", "3"), ("Snoozed", "1")))) + '</div>')
    rows = row("Highs after meals", "43 of 137 meals", "Peak", lv(231, 71, True)) + row("Highs after treating lows", "8 of 25 lows", "Peak", lv(247, 83, True)) + row("Lows after correcting highs", "2 of 25 lows")
    bottom = f'<div class="ph"><div class="sb"><span>2:30</span><span>100%</span></div><div class="bar">Insights<div class="ib">{icon("gear")}</div></div><div class="main" style="overflow:hidden">{rows}{links}</div>{nav}</div>'
    res = lambda t, c: f'<span style="font-size:15px;font-weight:500;color:{c}">{t}</span>'
    prev = lambda n, b, mv, d, r: f'<div style="display:flex;align-items:center;height:68px;border-bottom:1px solid {RULE}"><div style="flex:1"><div style="font-size:17px;font-weight:500">{n} <span style="color:{META};font-weight:400">{b}</span></div><div style="font-size:13px;color:{META};margin-top:3px">{mv} · {d}</div></div>{r}</div>'
    previous = f'<div class="ph">{head("Previous")}<div class="main" style="overflow:hidden">' + prev("Basal", "12 to 2 AM", "0.95 → 0.85 U/h", "14 Oct", res("Better", "#7fb78a")) + prev("I:C", "11 AM to 2 PM", "9.0 → 8.0 g/U", "20 Sep", res("Unclear", META)) + prev("Basal", "5 to 8 AM", "1.25 → 1.40 U/h", "2 Sep", res("Worse", "#e07a70")) + f'</div>{nav}</div>'
    restore = f'<div style="color:{BLUE};font-size:15px;font-weight:600;height:48px;display:flex;align-items:center;padding-left:12px">Restore</div>'
    snoozed = f'<div class="ph">{head("Snoozed")}<div class="main" style="overflow:hidden">' + row("Lows after meals", "Until 31 Dec", right=restore) + f'</div>{nav}</div>'
    bar = f'<div style="position:absolute;left:12px;right:12px;bottom:92px;height:52px;border-radius:12px;background:#3a342f;display:flex;align-items:center;padding:0 8px 0 16px;box-shadow:0 4px 12px #000a"><span style="flex:1;font-size:15px">Snoozed until 31 Dec</span><span style="color:{BLUE};font-size:15px;font-weight:600;padding:0 10px">Undo</span></div>'
    swipe = lambda shift: f'<div class="ph"><div class="sb"><span>2:30</span><span>100%</span></div><div class="bar">Insights<div class="ib">{icon("gear")}</div></div><div class="main" style="overflow:hidden">' + row("Highs after meals", "43 of 137 meals", "Peak", lv(231, 71, True)) + row("Highs after treating lows", "8 of 25 lows", "Peak", lv(247, 83, True)) + (row("Lows after meals", "6 of 137 meals", "Nadir", lv(62, 68, False), shift=150) if shift else "") + row("Lows after correcting highs", "2 of 25 lows") + links.replace('<span style="font-size:15px;color:#a49c90;margin-right:8px">1</span>', f'<span style="font-size:15px;color:{META};margin-right:8px">{2 if not shift else 1}</span>') + f'</div>{"" if shift else bar}{nav}</div>'
    return [("The end of the list", bottom), ("Previous", previous), ("Snoozed", snoozed), ("Swipe a row left", swipe(True)), ("After the swipe", swipe(False))]
shoot("u3-more", more())
# Tandem Source, locked 2026-12-17: the built screens' own pictures (harmonic-ui picture tests), framed like the others.
SHOTS = f"{HERE}/../harmonic-ui/src/test/snapshots/roborazzi/HarmonicPictureTests"
shot = lambda n: f'<div class="ph"><img src="file://{os.path.abspath(SHOTS)}/{n}.png" width="360" height="780"></div>'
shoot("ts1-tandem-source", [("Signed out", shot("tandemSource_signedOut")), ("Signed in", shot("tandemSource_signedIn")), ("Upload failed", shot("tandemSource_uploadFailed")), ("Password refused", shot("tandemSource_wrongPassword"))])
