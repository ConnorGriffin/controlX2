"""Pre-bolus to target (#54): the phone's screens at 360x780 dp, reusing now.py's drawing.
Every reading is made up: pump target 110, 1 U per 34, pre-bolus target 80.
Usage: python3 prebolus.py [sheet ...]   Writes now/pb*.png."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
want = sys.argv[1:]
sys.argv = [sys.argv[0], "-none-"]          # load now.py's drawing without redrawing its sheets
W = {"__file__": f"{HERE}/now.py"}; exec(open(W["__file__"]).read(), W)
sys.argv = [sys.argv[0]] + want
P = type("P", (), W)
icon, BLUE, ONBLUE, INK, META, RULE, SURF, RAIL, AMBER, MEAL = P.icon, P.BLUE, P.ONBLUE, P.INK, P.META, P.RULE, P.SURF, P.RAIL, P.AMBER, P.MEAL
TONAL = "#2f4058"
P.I["clock"] = '<circle cx="12" cy="12" r="8.500"/><path d="M12 7.500V12l3 2"/>'
shoot = W["shoot"]

def switch(on):
    return (f'<span style="width:52px;height:32px;border-radius:16px;background:{BLUE if on else RULE};position:relative;display:inline-block;flex:none">'
            f'<span style="position:absolute;top:4px;{"right" if on else "left"}:4px;width:24px;height:24px;border-radius:12px;background:{ONBLUE if on else META}"></span></span>')
CARET = f'<s style="display:inline-block;width:2px;height:30px;background:{BLUE};vertical-align:-5px;margin-left:2px"></s>'
KB = (lambda b: b[b.index('<div class="kb">'):-6])(P.bolus())
ln = lambda n, how, u: f'<div class="ln"><div><i>{n}</i>{"<em>"+how+"</em>" if how else ""}</div><b>{u} <u>U</u></b></div>'
def sheet(behind, body): return behind[:-6] + f'<div class="over"></div><div class="sheet2"><div class="hd"></div>{body}</div></div>'
def dose(label, units, btn): return (f'<div style="display:flex;align-items:center;justify-content:space-between;margin-top:14px"><div style="padding-left:16px"><div style="font-size:15px;color:{META}">{label}</div>'
                                    f'<div class="hero" style="font-size:40px;line-height:46px">{units} <u>U</u></div></div><div class="btn p" style="flex:none;width:154px">{btn}</div></div>')
def total(label, units): return (f'<div style="display:flex;align-items:center;justify-content:space-between;padding:16px 0"><span style="font-size:17px;font-weight:600;white-space:nowrap">{label}</span><span style="display:flex;align-items:center;gap:10px">'
                                 f'<div class="rnd">−</div><div class="hero" style="font-size:40px;line-height:48px;white-space:nowrap">{units} <u>U</u></div><div class="rnd">+</div></span></div>')
SWROW = lambda on: f'<div style="display:flex;align-items:center;justify-content:space-between;height:48px;margin-top:6px;font-size:17px"><span>Pre-bolus</span>{switch(on)}</div>'

# Start, A: a Pre-bolus switch in the Bolus panel's first step.
def start_off(): return sheet(P.high(), f'<div class="pad"><h3>Bolus</h3>{SWROW(False)}<div class="two" style="margin-top:6px"><div class="in on"><i>Carbs</i><b><span>45{CARET}</span><u>g</u></b></div><div class="in"><i>Blood sugar</i><b>212</b></div></div>{dose("Bolus", "6.70", "Next")}</div>{KB}')
def start_on(): return sheet(P.high(), f'<div class="pad"><h3>Pre-bolus</h3>{SWROW(True)}<div class="two" style="margin-top:6px"><div class="in"><i>Blood sugar</i><b>212</b></div><div class="in on"><i>Target</i><b><span>80{CARET}</span></b></div></div>{dose("Pre-bolus", "3.08", "Next")}</div>{KB}')
def start_recap(): return sheet(P.high(), f'<div class="pad" style="padding-bottom:34px"><h3 style="margin-left:-6px">{icon("back", 22, INK)}Pre-bolus</h3>'
                                 f'{ln("Blood sugar", "212, target 110, 1 U per 34", "+ 3.00")}{ln("Below target", "110 to 80, 1 U per 34", "+ 0.88")}{ln("On board", "", "− 0.80")}{total("Pre-bolus", "3.08")}<div class="btn p">Deliver</div></div>')

# Pending: a card on Now, where the Suggested card sits; Bolus reads Finish while one is pending.
def pcard():
    x = f'<div class="ib" style="width:48px;height:48px">{icon("x", 22, META, 2)}</div>'
    return (f'<div style="display:flex;align-items:center;background:{SURF};border-radius:16px;margin-top:12px;height:72px;padding:0 8px 0 16px;flex:none">'
            f'<div style="flex:1"><div style="font-size:13px;color:{META}">Pre-bolus · 2:15 PM</div><div style="font-size:22px;font-weight:600;margin-top:2px">3.08 <span style="font-size:15px;font-weight:400;color:{META}">U</span></div></div>'
            f'<div style="display:flex;align-items:center;gap:6px;font-size:17px;font-weight:600;margin-right:4px">{icon("clock", 20, META, 2)}15 min</div>{x}</div>')
def pending():
    return (P.now("dock", pcard(), 206).replace("2.45 <u>U</u>", "3.40 <u>U</u>").replace("<i>Bolus 40m ago</i><b>3.15", "<i>Bolus 15m ago</i><b>3.08")
            .replace(f'{icon("drop", 22)}Bolus</div>', f'{icon("drop", 22)}Finish</div>'))

# Finish: the Bolus panel at the meal, its recap taking off the part below target.
def finish_enter(): return sheet(pending(), f'<div class="pad"><h3>Finish</h3><div class="two"><div class="in on"><i>Carbs</i><b><span>45{CARET}</span><u>g</u></b></div><div class="in"><i>Blood sugar</i><b>142</b></div></div>{dose("Finish", "3.62", "Next")}</div>{KB}')
def finish_recap(): return sheet(pending(), f'<div class="pad" style="padding-bottom:34px"><h3 style="margin-left:-6px">{icon("back", 22, INK)}Finish</h3>'
                                 f'{ln("Carbs", "45 g, 1 U per 10 g", "4.50")}{ln("Blood sugar", "142, target 110, 1 U per 34", "+ 0.94")}{ln("On board", "", "− 0.94")}{ln("Pre-bolus", "2:15 PM, below target", "− 0.88")}'
                                 f'{total("Finish", "3.62")}<div class="btn p">Deliver</div></div>')

# Start, B: a third button on Now.
def three():
    b = f'<div class="btn p">{icon("drop", 22)}Bolus</div>'
    return P.now("dock", "", 290).replace(f'<div class="act">{b}', f'<div class="act" style="gap:8px">{b}<div class="btn q" style="font-size:15px">{icon("clock", 20, BLUE, 2)}Pre-bolus</div>').replace(f'{icon("carbs", 22, MEAL)}Log carbs', f'{icon("carbs", 20, MEAL)}Log carbs').replace('<div class="btn q">', '<div class="btn q" style="font-size:15px">', 1)

shoot("pb1-flow", [("1. Bolus, switch off", start_off()), ("2. Switch on", start_on()), ("3. Recap", start_recap()), ("4. Now, while pending", pending()), ("5. At the meal", finish_enter()), ("6. Finish recap", finish_recap())])
shoot("pb2-start", [("A. Switch in the Bolus panel", start_on()), ("B. A third button on Now", three())])

# Round 2: making Pending plainer on Now.
def pend(card, extra=lambda h: h):
    return extra(P.now("dock", card, 206).replace("2.45 <u>U</u>", "3.40 <u>U</u>").replace("<i>Bolus 40m ago</i><b>3.15", "<i>Bolus 15m ago</i><b>3.08"))
FIN = f'{icon("drop", 22)}Bolus</div>'
# A: a tinted card, the minutes large, Finish named for the pre-bolus.
def cardA():
    x = f'<div class="ib" style="width:48px;height:48px">{icon("x", 22, BLUE, 2)}</div>'
    return (f'<div style="display:flex;align-items:center;background:{TONAL};border-radius:16px;margin-top:12px;height:76px;padding:0 8px 0 16px;flex:none;color:{BLUE}">'
            f'{icon("clock", 30, BLUE, 2)}<div style="flex:1;margin-left:12px"><div style="font-size:24px;font-weight:600;color:{INK}">15 min</div><div style="font-size:14px;margin-top:2px">Pre-bolus 3.08 U · 2:15 PM</div></div>{x}</div>')
def pendA(): return pend(cardA(), lambda h: h.replace(f'<div class="btn p">{FIN}', f'<div class="btn p" style="flex:1.25;white-space:nowrap;font-size:16px;gap:6px">{icon("drop", 20)}Finish pre-bolus</div>'))
# B: the same card, plus the pre-bolus marked on the chart where it was given.
def pendB():
    h = pendA(); svg = re.search(r'<svg width="320" height="206".*?</svg>', h, re.S).group(0)
    x = (320-34)*33/36
    mark = (f'<path d="M{x:.1f} 8V{206-44}" stroke="{BLUE}" stroke-width="2" stroke-dasharray="3 4"/><rect x="{x-62:.1f}" y="0" width="62" height="18" rx="9" fill="{TONAL}"/>'
            f'<text x="{x-31:.1f}" y="13" text-anchor="middle" font-size="11" font-weight="600" fill="{BLUE}">Pre-bolus</text></svg>')
    return h.replace(svg, svg[:-6] + mark)
# C: no card; the Finish button carries the minutes and the X sits beside it.
def pendC():
    h = pend("")
    b = f'<div class="btn p">{icon("drop", 22)}Bolus</div>'; c = f'<div class="btn q">{icon("carbs", 22, MEAL)}Log carbs</div>'
    c2 = c.replace('class="btn q"', 'class="btn q" style="flex:none;height:48px"')
    row = (f'<div class="act" style="flex-direction:column;gap:10px"><div style="display:flex;gap:10px"><div class="btn p" style="justify-content:space-between;padding:0 14px;white-space:nowrap;min-width:0;font-size:16px">'
           f'<span style="display:flex;align-items:center;gap:8px">{icon("drop", 22)}Finish</span><span style="display:flex;align-items:center;gap:5px;font-weight:500">{icon("clock", 18, ONBLUE, 2)}15 min</span></div>'
           f'<div class="btn q" style="flex:none;width:56px">{icon("x", 22, META, 2)}</div></div>{c2}</div>')
    return h.replace(f'<div class="act">{b}{c}</div>', row)
shoot("pb3-pending", [("Picture 4 as drawn", pending()), ("A. Tinted card, minutes large", pendA()), ("B. A, plus a mark on the chart", pendB()), ("C. On the button itself", pendC())])

# Round 3: B with the locked type. The card uses the Suggested card's sizes; Finish keeps Bolus's.
def cardB2():
    x = f'<div class="ib" style="width:48px;height:48px">{icon("x", 22, BLUE, 2)}</div>'
    return (f'<div style="display:flex;align-items:center;background:{TONAL};border-radius:16px;margin-top:12px;height:72px;padding:0 8px 0 16px;flex:none">'
            f'<div style="flex:1"><div style="font-size:13px;color:{BLUE}">Pre-bolus · 3.08 U · 2:15 PM</div><div style="font-size:22px;font-weight:600;margin-top:2px">15 <span style="font-size:15px;font-weight:400;color:{META}">min</span></div></div>{x}</div>')
X0 = f'<div class="ib" style="width:48px;height:48px">{icon("x", 22, META, 2)}</div>'
SUG = (f'<div style="display:flex;align-items:center;background:{SURF};border-radius:16px;margin-top:12px;height:72px;padding:0 8px 0 16px;flex:none">'
       f'<div style="flex:1"><div style="font-size:13px;color:{META}">Suggested</div><div style="font-size:22px;font-weight:600;margin-top:2px">0.30 <span style="font-size:15px;font-weight:400;color:{META}">U</span></div></div>{X0}'
       f'<div style="height:48px;padding:0 20px;border-radius:24px;background:{TONAL};color:{BLUE};display:flex;align-items:center;font-size:17px;font-weight:600">Deliver</div></div>')
def pendB2():
    h = pend(cardB2(), lambda h: h.replace(FIN, f'{icon("drop", 22)}Finish</div>'))
    svg = re.search(r'<svg width="320" height="206".*?</svg>', h, re.S).group(0); x = (320-34)*33/36
    mark = (f'<path d="M{x:.1f} 8V{206-44}" stroke="{BLUE}" stroke-width="2" stroke-dasharray="3 4"/><rect x="{x-70:.1f}" y="0" width="70" height="20" rx="10" fill="{TONAL}"/>'
            f'<text x="{x-35:.1f}" y="14" text-anchor="middle" font-size="12" fill="{BLUE}">Pre-bolus</text></svg>')
    return h.replace(svg, svg[:-6] + mark)
shoot("pb4-pending", [("B as drawn", pendB()), ("B, locked type", pendB2()), ("Suggested card, as locked", P.now("dock", SUG, 206))])

# Question 6: at a high meal reading the calculator already took all of on board off, pre-bolus included.
def fin_recap(bg, corr, ob, pre, dose, card=None):
    behind = pendB2()
    return sheet(behind, f'<div class="pad" style="padding-bottom:34px"><h3 style="margin-left:-6px">{icon("back", 22, INK)}Finish</h3>'
                 f'{ln("Carbs", "45 g, 1 U per 10 g", "4.50")}{ln("Blood sugar", f"{bg}, target 110, 1 U per 34", "+ "+corr)}{ln("On board", "", "− "+ob)}{ln("Pre-bolus", "2:15 PM, below target", "− "+pre)}'
                 f'{total("Finish", dose)}<div class="btn p">Deliver</div></div>')
shoot("pb5-high", [("At 142: takes off 0.88", fin_recap(142, "0.94", "0.94", "0.88", "3.62")), ("At 260, always 0.88", fin_recap(260, "4.41", "3.40", "0.88", "4.63")), ("At 260, only what's left", fin_recap(260, "4.41", "3.40", "0.00", "5.51"))])

# Question 7: Day's list shows the pre-bolus as its own row, with the minutes to the meal.
def day_pre():
    d = P.day(); r = lambda t, ic, c, n, g, u: (f'<div style="display:flex;align-items:center;height:48px;border-bottom:1px solid {RULE};font-size:15px"><span style="width:80px;color:{META}">{t}</span>{icon(ic, 18, c, 2)}'
        f'<span style="flex:1;margin-left:10px">{n}</span><span style="color:{META};margin-right:16px">{g}</span><b style="font-weight:600">{u} <span style="font-weight:400;color:{META}">U</span></b></div>')
    old = d[d.index('<div style="margin-top:8px;flex:none">'):d.index('</div></div><div class="nav">')]
    new = '<div style="margin-top:8px;flex:none">' + r("6:55 AM", "drop", MEAL, "Meal", "13 g", "1.86") + r("12:15 PM", "clock", BLUE, "Pre-bolus", "18 min", "3.08") + r("12:33 PM", "drop", MEAL, "Meal", "45 g", "3.62")
    return d.replace(old, new)
shoot("pb6-day", [("Day, today", P.day()), ("Day, with a pre-bolus", day_pre())])

# The whole set, as it would lock.
def settings_pre():
    rowx = lambda n, v: f'<div style="display:flex;align-items:center;height:60px;font-size:17px;border-top:1px solid {RULE}"><span style="flex:1">{n}</span><span style="color:{META};font-size:15px;margin-right:8px">{v}</span>' + icon("next", 18, META, 2) + '</div>'
    end = 'Synced 2:05 PM</span>' + icon("next", 18, META, 2) + '</div>'
    return P.settings().replace(end, end + rowx("Suggested boluses", "On") + rowx("Pre-bolus target", "80 mg/dL"), 1)
def ended():
    bar = (f'<div style="position:absolute;left:12px;right:12px;bottom:172px;height:52px;border-radius:12px;background:#3a3430;display:flex;align-items:center;justify-content:space-between;padding:0 8px 0 16px;font-size:15px;box-shadow:0 4px 12px #0008">'
           f'Pre-bolus ended<span style="color:{BLUE};font-weight:600;padding:0 12px">Undo</span></div>')
    return P.now("dock", "", 290).replace("2.45 <u>U</u>", "3.40 <u>U</u>").replace("<i>Bolus 40m ago</i><b>3.15", "<i>Bolus 15m ago</i><b>3.08")[:-6] + bar + '</div>'
shoot("pb7-final", [("Start", start_on()), ("Start recap", start_recap()), ("Pending on Now", pendB2()), ("Ended with X", ended()),
                    ("Finish recap", fin_recap(142, "0.94", "0.94", "0.88", "3.62")), ("Day", day_pre()), ("Settings", settings_pre())])
