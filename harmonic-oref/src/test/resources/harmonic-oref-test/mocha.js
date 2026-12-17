// Just enough of mocha to run oref0's own tests: describe, it, and a result per test,
// titled as mocha titles them ("<file> | <describes> <it>").
var __results = [];
var __suite = [];
var __file = '';

function describe(name, fn) {
    __suite.push(name);
    try { fn(); } finally { __suite.pop(); }
}

function it(name, fn) {
    var title = __file + ' | ' + __suite.concat([name]).join(' ');
    if (!fn) { __results.push({ title: title, state: 'pending' }); return; }
    try {
        fn();
        __results.push({ title: title, state: 'passed' });
    } catch (e) {
        __results.push({ title: title, state: 'failed', error: String(e && e.message || e) });
    }
}

function __runTestFile(name) {
    __file = name;
    __require('harmonic-oref-test/main.js', '../oref0/tests/' + name);
    return JSON.stringify(__results);
}
