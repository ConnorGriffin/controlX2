// Writes the advisor's answers under Node (V8) for made-up scenarios, so the JVM test
// (NodeAnswersTest) can check that the app's QuickJS gives the same answers. It loads
// the same files through the same loader the app uses (Oref0Runtime.kt).
//
//   node harmonic-oref/src/test/node/node-answers.js
//
// writes src/test/resources/harmonic-oref-test/scenarios.json and node-answers.json.
// Every number in the scenarios is made up.
'use strict';
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const module_ = path.resolve(__dirname, '../../..');
const main = path.join(module_, 'src/main/resources');
const out = path.join(module_, 'src/test/resources/harmonic-oref-test');

function read(p) { return fs.readFileSync(path.join(main, p), 'utf8'); }

vm.runInThisContext(read('harmonic-oref/require.js'));
const files = read('oref0/modules.txt').split('\n').filter(Boolean).concat(['harmonic-oref/advise.js']);
for (const f of files) {
    vm.runInThisContext('__define(' + JSON.stringify(f) + ', function (exports, require, module, __filename) {\n' + read(f) + '\n});', { filename: f });
}
const advise = vm.runInThisContext("__require('harmonic-oref/main.js', './advise.js')");

// 2026-03-10 15:00 in Phoenix (UTC-7).
const NOW = Date.UTC(2026, 2, 10, 22, 0, 0);
const MIN = 60000;

// One segment, so the answers are the same on a device in any time zone (Oref0DeviceTest).
const profile = {
    diaHours: 5,
    segments: [{ startMinute: 0, basalRate: 0.9, isf: 45, carbRatio: 8, targetBg: 110 }],
};
const preferences = { enableSMB_always: true, enableUAM: true, bolus_increment: 0.05, curve: 'rapid-acting', max_iob: 6 };

function glucose(from, to) { // a straight line from `from` 3 h ago to `to` now, every 5 min
    const g = [];
    for (let m = 180; m >= 0; m -= 5) g.push({ t: NOW - m * MIN, mgdl: Math.round(to - (to - from) * m / 180) });
    return g;
}
function basalAt(rate) { // Control-IQ rows every 5 min for 12 h
    const b = [];
    for (let m = 720; m >= 5; m -= 5) b.push({ t: NOW - m * MIN, minutes: 5, rate: typeof rate === 'function' ? rate(m) : rate });
    return b;
}
function scenario(name, s) {
    return Object.assign({ name: name, now: NOW, boluses: [], carbs: [], profile: profile, maxBasal: 3.6, preferences: preferences }, s);
}

const scenarios = [
    scenario('rising, nothing on board', { glucose: glucose(140, 210), basal: basalAt(0.9) }),
    scenario('after a meal bolus', {
        glucose: glucose(110, 175), basal: basalAt(m => (m < 60 ? 1.6 : 0.9)),
        boluses: [{ t: NOW - 50 * MIN, units: 5 }], carbs: [{ t: NOW - 50 * MIN, grams: 45 }],
    }),
    scenario('falling toward a low', { glucose: glucose(140, 78), basal: basalAt(m => (m < 30 ? 0 : 0.9)) }),
    scenario('high with a lot on board', {
        glucose: glucose(160, 230), basal: basalAt(2.5),
        boluses: [{ t: NOW - 40 * MIN, units: 8 }, { t: NOW - 100 * MIN, units: 1.2 }],
    }),
    scenario('Control-IQ correction just given', {
        glucose: glucose(170, 195), basal: basalAt(1.8),
        boluses: [{ t: NOW - 2 * MIN, units: 0.6 }], carbs: [{ t: NOW - 200 * MIN, grams: 20 }],
    }),
];

const answers = scenarios.map(s => ({ name: s.name, answer: JSON.parse(advise(JSON.stringify(s))) }));
fs.writeFileSync(path.join(out, 'scenarios.json'), JSON.stringify(scenarios, null, 1) + '\n');
fs.writeFileSync(path.join(out, 'node-answers.json'), JSON.stringify(answers, null, 1) + '\n');
answers.forEach(a => console.log(a.name + ': ' + (a.answer.suggestion.units || 0) + ' U; ' + a.answer.suggestion.reason));
