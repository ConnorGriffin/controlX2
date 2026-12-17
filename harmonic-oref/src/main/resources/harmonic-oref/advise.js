// Harmonic's call into oref0: one function, JSON in, JSON out. It turns Harmonic's
// inputs (Oref0Inputs.kt) into oref0's own shapes, runs oref0's IOB, meal (COB) and
// determine-basal steps, and returns oref0's answer unchanged beside the IOB, COB and
// glucose status it was given. Every number oref0 decides is oref0's; this file only
// arranges inputs. docs/oref0.md names each mapping.
'use strict';

var getIob = require('../oref0/lib/iob');
var getMeal = require('../oref0/lib/meal');
var getLastGlucose = require('../oref0/lib/glucose-get-last');
var determineBasal = require('../oref0/lib/determine-basal/determine-basal');
var tempBasalFunctions = require('../oref0/lib/basal-set-temp');
var profileDefaults = require('../oref0/lib/profile/index').defaults;
var basal = require('../oref0/lib/profile/basal');
var isf = require('../oref0/lib/profile/isf');
var targets = require('../oref0/lib/profile/targets');

function iso(ms) { return new Date(ms).toISOString(); }

function hhmmss(minutes) {
    function two(n) { return (n < 10 ? '0' : '') + n; }
    return two(Math.floor(minutes / 60)) + ':' + two(minutes % 60) + ':00';
}

// The segment in force at `date`'s time of day (on this process's clock zone, as
// oref0's own lookups read it).
function segmentAt(segments, date) {
    var minutes = date.getHours() * 60 + date.getMinutes();
    var found = segments[0];
    segments.forEach(function (s) { if (s.startMinute <= minutes) found = s; });
    return found;
}

function buildProfile(input, now) {
    var segments = input.profile.segments.slice().sort(function (a, b) { return a.startMinute - b.startMinute; });
    var profile = profileDefaults();
    Object.keys(input.preferences).forEach(function (key) { profile[key] = input.preferences[key]; });
    profile.dia = input.profile.diaHours;
    profile.basalprofile = segments.map(function (s, i) {
        return { i: i, start: hhmmss(s.startMinute), minutes: s.startMinute, rate: s.basalRate };
    });
    profile.isfProfile = {
        units: 'mg/dL',
        sensitivities: segments.map(function (s, i) {
            return { i: i, start: hhmmss(s.startMinute), offset: s.startMinute, x: i, sensitivity: s.isf };
        })
    };
    profile.current_basal = basal.basalLookup(profile.basalprofile, now);
    profile.max_daily_basal = basal.maxDailyBasal({ basals: profile.basalprofile });
    profile.max_basal = input.maxBasal;
    profile.sens = isf.isfLookup(profile.isfProfile, now)[0];
    var segment = segmentAt(segments, now);
    profile.carb_ratio = segment.carbRatio;
    var range = targets.bound_target_range({ low: segment.targetBg, high: segment.targetBg });
    profile.min_bg = Math.round(range.min_bg);
    profile.max_bg = Math.round(range.max_bg);
    profile.out_units = 'mg/dL';
    profile.temptargetSet = false;
    return profile;
}

function newestFirst(a, b) { return b.date - a.date; }

function advise(json) {
    var input = JSON.parse(json);
    var now = new Date(input.now);
    var clock = iso(input.now);
    var profile = buildProfile(input, now);

    var glucose = input.glucose.map(function (g) {
        return { date: g.t, dateString: iso(g.t), sgv: g.mgdl, glucose: g.mgdl, type: 'sgv' };
    }).sort(newestFirst);

    var history = [];
    input.boluses.forEach(function (b) {
        history.push({ _type: 'Bolus', timestamp: iso(b.t), amount: b.units, date: b.t });
    });
    input.basal.forEach(function (d) {
        history.push({ eventType: 'Temp Basal', timestamp: iso(d.t), rate: d.rate, duration: d.minutes, date: d.t });
    });
    history.sort(newestFirst);

    var carbs = input.carbs.map(function (c) { return { created_at: iso(c.t), carbs: c.grams }; });

    // oref0 needs a reading: its meal step cannot run without one.
    if (!glucose.length) return JSON.stringify({ suggestion: { error: 'No glucose reading to work from' } });

    var iob = getIob({ history: history, profile: profile, clock: clock });
    var meal = getMeal({
        history: history, profile: profile, basalprofile: profile.basalprofile,
        clock: clock, carbs: carbs, glucose: glucose
    });
    var glucoseStatus = getLastGlucose(glucose);

    // The rate running now, as oref0 asks for it: the latest delivery, if it has not ended.
    var currenttemp = { temp: 'absolute', rate: 0, duration: 0 };
    var last = input.basal.reduce(function (a, d) { return !a || d.t > a.t ? d : a; }, null);
    if (last) {
        var left = (last.t + last.minutes * 60000 - input.now) / 60000;
        if (left > 0) currenttemp = { temp: 'absolute', rate: last.rate, duration: Math.round(left) };
    }

    // Harmonic always asks for microbolus advice (microBolusAllowed), with autosens neutral.
    var suggestion = determineBasal(glucoseStatus, currenttemp, iob, profile, { ratio: 1 }, meal,
        tempBasalFunctions, true, null, now);

    return JSON.stringify({
        suggestion: suggestion,
        iob: iob[0],
        meal: meal,
        glucoseStatus: glucoseStatus,
        currenttemp: currenttemp,
        profile: {
            current_basal: profile.current_basal, sens: profile.sens, carb_ratio: profile.carb_ratio,
            min_bg: profile.min_bg, max_iob: profile.max_iob
        }
    });
}

module.exports = advise;
