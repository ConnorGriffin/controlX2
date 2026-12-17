"""Suggested boluses (#53 pieces 4-5): the phone's screens at 360x780 dp and the watch's Suggested page
at 454x454, reusing now.py's and garmin-pump's draw4.py's drawing. Every reading is made up.
Usage: python3 suggest.py [sheet ...]   Writes now/sg*.png."""
import os, re, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__))
want = sys.argv[1:]
sys.argv = [sys.argv[0], "-none-"]          # load the other scripts' drawing without redrawing their sheets
W = {"__file__": f"{HERE}/now.py"}; exec(open(W["__file__"]).read(), W)
G = {"__file__": os.path.expanduser("~/Code/ConnorGriffin/garmin-pump/mockups/draw4.py")}; exec(open(G["__file__"]).read(), G)
sys.argv = [sys.argv[0]] + want
P = type("P", (), W); Q = type("Q", (), G)   # P: phone, Q: watch
icon, BLUE, ONBLUE, INK, META, RULE, SURF, CANVAS, AMBER = P.icon, P.BLUE, P.ONBLUE, P.INK, P.META, P.RULE, P.SURF, P.CANVAS, P.AMBER
TONAL = "#2f4058"

# Phone: the card on Now, above Bolus and Log carbs.
def card(units="0.30"):
    x = f'<div class="ib" style="width:48px;height:48px">{icon("x", 22, META, 2)}</div>'
    go = f'<div style="height:48px;padding:0 20px;border-radius:24px;background:{TONAL};color:{BLUE};display:flex;align-items:center;font-size:17px;font-weight:600">Deliver</div>'
    return (f'<div style="display:flex;align-items:center;background:{SURF};border-radius:16px;margin-top:12px;height:72px;padding:0 8px 0 16px;flex:none">'
            f'<div style="flex:1"><div style="font-size:13px;color:{META}">Suggested</div><div style="font-size:22px;font-weight:600;margin-top:2px">{units} <span style="font-size:15px;font-weight:400;color:{META}">U</span></div></div>{x}{go}</div>')
def now_card(units="0.30"): return P.now("dock", card(units), 206)

# Phone: the notification, as Android draws one, over the lock screen.
def shade(units="0.30"):
    act = lambda t: f'<span style="color:{BLUE};font-size:14px;font-weight:600;padding:0 14px 0 0">{t}</span>'
    note = (f'<div style="background:#2a2522;border-radius:24px;padding:14px 16px 12px;margin:0 10px">'
            f'<div style="display:flex;align-items:center;gap:8px;font-size:12px;color:{META}"><span style="width:20px;height:20px;border-radius:10px;background:{BLUE};display:grid;place-items:center">{icon("drop", 12, ONBLUE)}</span>Harmonic · now</div>'
            f'<div style="font-size:16px;font-weight:600;margin-top:8px">Suggested {units} U</div>'
            f'<div style="display:flex;margin-top:12px">{act("Deliver")}{act("Dismiss")}</div></div>')
    clock = f'<div style="text-align:center;font-size:72px;font-weight:300;margin:70px 0 40px;letter-spacing:-.02em">2:30</div>'
    return f'<div class="ph" style="background:#16130f"><div class="sb"><span></span><span>100%</span></div>{clock}{note}</div>'

# Phone: Settings, with its new row, and the Suggested boluses page.
def settings_row(): return P.settings().replace('<span style="flex:1">Tandem Source</span>', '<span style="flex:1">Tandem Source</span>').replace(
    'Synced 2:05 PM</span>' + icon("next", 18, META, 2) + '</div>',
    'Synced 2:05 PM</span>' + icon("next", 18, META, 2) + f'</div><div style="display:flex;align-items:center;height:60px;font-size:17px;border-top:1px solid {RULE}"><span style="flex:1">Suggested boluses</span><span style="color:{META};font-size:15px;margin-right:8px">On</span>' + icon("next", 18, META, 2) + '</div>', 1)
def switch(on=True):
    return (f'<span style="width:52px;height:32px;border-radius:16px;background:{BLUE if on else RULE};position:relative;display:inline-block">'
            f'<span style="position:absolute;top:4px;{"right" if on else "left"}:4px;width:24px;height:24px;border-radius:12px;background:{ONBLUE if on else META}"></span></span>')
def page(on=True):
    row = lambda n, v, last=False: f'<div style="display:flex;align-items:center;height:60px;font-size:17px;{"" if last else f"border-bottom:1px solid {RULE}"}"><span style="flex:1">{n}</span>{v}</div>'
    val = lambda n, u: f'<b style="font-size:17px;font-weight:600">{n} <span style="font-weight:400;color:{META};font-size:15px">{u}</span></b>'
    head = f'<div class="sb"><span>2:30</span><span>100%</span></div><div class="bar" style="padding-left:4px;justify-content:flex-start;gap:4px"><div class="ib">{icon("back", 24, INK)}</div>Suggested boluses</div>'
    c = lambda b, mt: f'<div style="background:{SURF};border-radius:16px;padding:0 14px 0 16px;margin-top:{mt}px;flex:none{";opacity:.45" if not on and mt > 4 else ""}">{b}</div>'
    return f'<div class="ph">{head}<div class="main">' + c(row("Suggestions", switch(on), True), 4) + c(row("Max on board", val("10.00", "U")) + row("Largest", val("30", "min of basal"), True), 12) + '</div></div>'

# Phone: Day's list with a delivered suggestion.
def day_row():
    d = P.day(); old = re.search(r'<div style="display:flex;align-items:center;height:48px[^"]*">(?:(?!</div>).)*10:20 AM.*?</b></div>', d).group(0)
    new = (f'<div style="display:flex;align-items:center;height:48px;border-bottom:1px solid {RULE};font-size:15px"><span style="width:80px;color:{META}">10:20 AM</span>'
           f'{icon("corr", 18, BLUE, 2)}<span style="flex:1;margin-left:10px">Suggested</span><b style="font-weight:600">0.30 <span style="font-weight:400;color:{META}">U</span></b></div>')
    return d.replace(old, new)

# Watch: the Suggested page, between Glucose and Actions.
def dots(i): return "".join(f'<circle cx="17" cy="{Q.R-24+24*k}" r="{6 if k == i else 5}" fill="{Q.INK if k == i else "#6B645B"}"/>' for k in (0, 1, 2))
def watch(units="0.30 U"):
    T, R = Q.T, Q.R
    return (Q.header("live") + Q.reading(R, 58, 74, "live") + T(R, 114, "Suggested", 31, Q.META) + T(R, 166, units, 74, Q.INK, 400, "middle", Q.NUM)
            + Q.btn(44, 214, 366, 96, 48, Q.BLUE) + Q.icon(R-74, 261, 34, "drop", "#0A1526", 2.4) + T(R-46, 263, "Deliver", 34, "#0A1526", 650, "start")
            + Q.btn(96, 326, 262, 76, 38, Q.SURF) + T(R, 364, "Dismiss", 31, Q.INK) + dots(1))
def disc(b, z=0.79): return f'<svg width="{454*z:.0f}" height="{454*z:.0f}" viewBox="0 0 454 454" style="display:block;margin-top:40px"><defs><linearGradient id="hair" x2="0" y2="1"><stop stop-color="#fff" stop-opacity=".85"/><stop offset=".5" stop-color="#fff" stop-opacity=".12"/></linearGradient><filter id="lift" x="-20%" y="-20%" width="140%" height="150%"><feDropShadow dy="5" stdDeviation="7" flood-opacity=".85"/></filter></defs><clipPath id="disc"><circle cx="227" cy="227" r="227"/></clipPath><g clip-path="url(#disc)"><rect width="454" height="454" fill="#000"/>{b}</g></svg>'
P.CSS += Q.FACE + "svg text{font-family:Roboto}"
W["CSS"] = P.CSS
shoot = W["shoot"]

shoot("sg1-suggested", [("Now", now_card()), ("Notification", shade()), ("Watch, between Glucose and Actions", f'<div style="width:360px;display:flex;justify-content:center">{disc(watch())}</div>'),
                        ("Day", day_row()), ("Settings", settings_row()), ("Suggested boluses", page())])

# Phone: why, the panel the card opens. oref0's eventual BG, its forecast, insulin still needed, on board.
def forecast(w=320, h=150):
    import math
    past = [P.V[i] for i in range(13, 37)]; now_g = past[-1]                     # the last two hours, as Now draws them
    ahead = [now_g + (172-now_g)*(1-math.exp(-k/7)) for k in range(1, 25)]      # oref0's forecast, made up, ending at 172
    x1, y0, y1 = w-34, 10, h-26; n = len(past)+len(ahead)-1; X = lambda i: x1*i/n; Y = lambda g: y1-(g-60)/150*(y1-y0)
    a = [(X(i), Y(g)) for i, g in enumerate(past)]; b = [(X(len(past)-1+i), Y(g)) for i, g in enumerate([now_g]+ahead)]
    lines = "".join(f'<path d="M0 {Y(g)}H{x1+6}" stroke="#7ec476" stroke-opacity=".6" stroke-width="1.5" stroke-dasharray="1 6" stroke-linecap="round"/><text x="{w}" y="{Y(g)+4}" text-anchor="end" font-size="12" fill="{META}">{g}</text>' for g in (180, 70))
    nx = X(len(past)-1)
    return (f'<svg width="{w}" height="{h}" style="display:block;margin-top:10px">{lines}<path d="M{nx} {y0}V{y1+4}" stroke="{RULE}" stroke-width="1.5"/>'
            f'<path d="{P.smooth(a)}" fill="none" stroke="{P.OK}" stroke-width="3.5" stroke-linecap="round"/><path d="{P.smooth(b)}" fill="none" stroke="{P.OK}" stroke-opacity=".7" stroke-width="3" stroke-dasharray="0 7" stroke-linecap="round"/>'
            f'<circle cx="{nx}" cy="{Y(now_g)}" r="5.5" fill="#fff" stroke="{P.OK}" stroke-width="3"/><circle cx="{x1}" cy="{Y(172)}" r="5" fill="none" stroke="{P.OK}" stroke-width="2.5"/>'
            + "".join(f'<text x="{x}" y="{h-4}" text-anchor="{an}" font-size="12" fill="{META}">{t}</text>' for x, t, an in ((0, "12:30", "start"), (nx, "Now", "middle"), (x1, "4:30", "middle"))) + '</svg>')
def why():
    ln = lambda n, v, u: f'<div style="display:flex;justify-content:space-between;align-items:baseline;padding:12px 0;border-bottom:1px solid {RULE}"><span style="font-size:17px">{n}</span><b style="font-size:20px;font-weight:600">{v} <span style="font-size:15px;font-weight:400;color:{META}">{u}</span></b></div>'
    body = (f'<div class="pad" style="padding-bottom:34px"><h3>Suggested</h3>{forecast()}<div style="margin-top:6px">{ln("Heading to", "172", "mg/dL")}{ln("Still needed", "0.62", "U")}{ln("On board", "2.45", "U")}</div>'
            f'<div style="display:flex;align-items:center;justify-content:space-between;padding:16px 0 14px"><span style="font-size:17px;font-weight:600">Suggested</span><div class="hero" style="font-size:44px;line-height:48px">0.30 <u>U</u></div></div>'
            f'<div style="display:flex;gap:12px"><div class="btn q" style="flex:none;width:120px">Dismiss</div><div class="btn p">Deliver</div></div></div>')
    return now_card()[:-6] + f'<div class="over"></div><div class="sheet2"><div class="hd"></div>{body}</div></div>'
shoot("sg2-why", [("Now", now_card()), ("Tap the card", why())])

# Round 3: the why is always shown. Now's chart runs on into oref0's forecast; the card and the notification carry the numbers.
def nowchart(w=320, h=206, end=172):
    import math
    past = P.V; now_g = past[-1]; ahead = [now_g + (end-now_g)*(1-math.exp(-k/5)) for k in range(1, 13)]   # one hour ahead, made up
    x1, y0, y1 = w-34, 14, h-44; n = len(past)+len(ahead)-1; X = lambda i: x1*i/n; Y = lambda g: y1-(g-50)/170*(y1-y0)
    a = [(X(i), Y(g)) for i, g in enumerate(past)]; b = [(X(len(past)-1+i), Y(g)) for i, g in enumerate([now_g]+ahead)]; nx = X(len(past)-1)
    st = lambda g, c: f'<stop offset="{(Y(g)-Y(220))/(Y(50)-Y(220)):.3f}" stop-color="{c}"/>'
    return (f'<svg width="{w}" height="{h}" style="display:block"><defs><linearGradient id="zs" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="{Y(220)}" y2="{Y(50)}">{st(181,P.HIGH)}{st(179,P.OK)}{st(71,P.OK)}{st(69,P.LOW)}</linearGradient><linearGradient id="fs" x2="0" y2="1"><stop stop-color="#7f9bbf" stop-opacity=".34"/><stop offset="1" stop-color="#7f9bbf" stop-opacity="0"/></linearGradient></defs>'
        + "".join(f'<path d="M0 {Y(g)}H{x1+6}" stroke="#7ec476" stroke-opacity=".6" stroke-width="1.5" stroke-dasharray="1 6" stroke-linecap="round"/><text x="{w}" y="{Y(g)+4}" text-anchor="end" font-size="12" fill="{META}">{g}</text>' for g in (180, 70))
        + f'<path d="{P.smooth(a)}L{nx} {y1+8}L0 {y1+8}Z" fill="url(#fs)"/><path d="{P.smooth(a)}" fill="none" stroke="url(#zs)" stroke-width="3.5" stroke-linecap="round"/>'
        + f'<path d="{P.smooth(b)}" fill="none" stroke="{P.OK}" stroke-opacity=".75" stroke-width="3" stroke-dasharray="0 7" stroke-linecap="round"/><circle cx="{x1}" cy="{Y(end)}" r="5" fill="none" stroke="{P.OK}" stroke-width="2.5"/>'
        + f'<circle cx="{nx}" cy="{a[-1][1]}" r="10" fill="{P.OK}" opacity=".28"/><circle cx="{nx}" cy="{a[-1][1]}" r="5.5" fill="#fff" stroke="{P.OK}" stroke-width="3"/>'
        + "".join(f'<circle cx="{X(i)}" cy="{y1+10}" r="5" fill="{BLUE}"/>' for i in (9, 28))
        + "".join(f'<text x="{X(i)}" y="{h-6}" text-anchor="{an}" font-size="12" fill="{META}">{t}</text>' for i, t, an in ((0, "11:30", "start"), (12, "12:30", "middle"), (24, "1:30", "middle"), (36, "Now", "middle"))) + '</svg>')
def card3(units="0.30"):
    x = f'<div class="ib" style="width:48px;height:48px">{icon("x", 22, META, 2)}</div>'
    go = f'<div style="height:48px;padding:0 20px;border-radius:24px;background:{TONAL};color:{BLUE};display:flex;align-items:center;font-size:17px;font-weight:600">Deliver</div>'
    v = lambda n, val, u: f'<div style="flex:1"><div style="font-size:12px;color:{META}">{n}</div><div style="font-size:17px;font-weight:600;margin-top:2px">{val} <span style="font-size:13px;font-weight:400;color:{META}">{u}</span></div></div>'
    return (f'<div style="background:{SURF};border-radius:16px;margin-top:12px;padding:12px 8px 12px 16px;flex:none">'
            f'<div style="display:flex;align-items:center"><div style="flex:1"><div style="font-size:13px;color:{META}">Suggested</div><div style="font-size:22px;font-weight:600;margin-top:2px">{units} <span style="font-size:15px;font-weight:400;color:{META}">U</span></div></div>{x}{go}</div>'
            f'<div style="display:flex;margin-top:10px;padding-top:10px;border-top:1px solid {RULE};margin-right:8px">{v("Heading to", "172", "mg/dL")}{v("Still needed", "0.62", "U")}</div></div>')
def now3():
    h = P.now("dock", card3(), 160)
    return h.replace(P.chart(320, 160), nowchart(320, 160))
def shade3(): return shade().replace('<div style="display:flex;margin-top:12px">', f'<div style="font-size:14px;color:{META};margin-top:4px">Heading to 172 · Still needed 0.62 U</div><div style="display:flex;margin-top:12px">')
shoot("sg3-always", [("Now", now3()), ("Notification", shade3())])

# The whole set, as it would lock.
shoot("sg4-final", [("Now", now3()), ("Notification", shade3()), ("Day", day_row()), ("Settings", settings_row()), ("Suggested boluses", page())])
