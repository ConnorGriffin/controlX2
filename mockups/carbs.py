"""Carbs needed: oref0's carbsReq beside the suggested boluses, drawn on now.py's and suggest.py's
phone screens at 360x780 dp. Every reading is made up.
Usage: python3 carbs.py [sheet ...]   Writes now/cn*.png."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
want = sys.argv[1:]
sys.argv = [sys.argv[0], "-none-"]          # load suggest.py's drawing without redrawing its sheets
S = {"__file__": f"{HERE}/suggest.py"}; exec(open(S["__file__"]).read(), S)
sys.argv = [sys.argv[0]] + want
P = S["P"]; icon, BLUE, INK, META, RULE, SURF, MEAL = P.icon, P.BLUE, P.INK, P.META, P.RULE, P.SURF, P.MEAL
shoot = S["shoot"]
FOODTONAL = "#263a3a"
P.I["fall"] = '<path d="M6 6l12 12M18 8v10H8"/>'

# Now, falling: the reading as it would read when oref0 asks for carbs.
def falling(h):
    return re.sub(r'<div class="num">142.*?</div>', f'<div class="num">96{icon("fall", 40, P.OK, 2.6)}</div>', h, count=1, flags=re.S)

# The card, in the Suggested card's place and shape: grams over Heading to and Low in.
def card(grams="15", head="62", mins="25"):
    x = f'<div class="ib" style="width:48px;height:48px">{icon("x", 22, META, 2)}</div>'
    go = f'<div style="height:48px;padding:0 20px;border-radius:24px;background:{FOODTONAL};color:{MEAL};display:flex;align-items:center;font-size:17px;font-weight:600">Log</div>'
    v = lambda n, val, u: f'<div style="flex:1"><div style="font-size:12px;color:{META}">{n}</div><div style="font-size:17px;font-weight:600;margin-top:2px">{val} <span style="font-size:13px;font-weight:400;color:{META}">{u}</span></div></div>'
    return (f'<div style="background:{SURF};border-radius:16px;margin-top:12px;padding:12px 8px 12px 16px;flex:none">'
            f'<div style="display:flex;align-items:center"><div style="flex:1"><div style="font-size:13px;color:{META}">Carbs needed</div><div style="font-size:22px;font-weight:600;margin-top:2px">{grams} <span style="font-size:15px;font-weight:400;color:{META}">g</span></div></div>{x}{go}</div>'
            f'<div style="display:flex;margin-top:10px;padding-top:10px;border-top:1px solid {RULE};margin-right:8px">{v("Heading to", head, "mg/dL")}{v("Low in", mins, "min")}</div></div>')
def now_card(): return falling(P.now("dock", card(), 160))

# The notification: the suggestion's shape, Dismiss only; a tap opens Now.
def shade():
    h = S["shade"]("0.30").replace("Suggested 0.30 U", "Carbs needed 15 g")
    h = h.replace(f'<span style="color:{BLUE};font-size:14px;font-weight:600;padding:0 14px 0 0">Deliver</span>', "")
    return h.replace('<div style="display:flex;margin-top:12px">', f'<div style="font-size:14px;color:{META};margin-top:4px">Heading to 62 · Low in 25 min</div><div style="display:flex;margin-top:12px">')

# Log on the card: the Log carbs panel, its grams filled in from the card.
def logged():
    h = P.panel("carbs").replace(">20<", ">15<")
    return now_card()[:-6] + h[h.index('<div class="over">'):]

shoot("cn1-structure", [("Now", now_card()), ("Notification", shade()), ("Log on the card", logged())])
