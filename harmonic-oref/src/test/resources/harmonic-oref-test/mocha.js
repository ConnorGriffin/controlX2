// Just enough of mocha to run oref0's own tests: describe, it, and a result per test,
// titled as mocha titles them ("<file> | <describes> <it>").
// oref0's tests build their history back from the time they run (Date.now(), new Date()), and
// some read the time of day: one IOB test fails while its history crosses midnight. Every run
// is at the same moment, noon in the tests' zone, so the results are the same at any hour.
var __pinnedNow = Date.parse('2026-03-10T12:00:00-07:00');
(function (RealDate) {
    function PinnedDate() {
        if (!(this instanceof PinnedDate)) return new RealDate(__pinnedNow).toString();
        if (arguments.length === 0) return new RealDate(__pinnedNow);
        var args = [null].concat(Array.prototype.slice.call(arguments));
        return new (Function.prototype.bind.apply(RealDate, args))();
    }
    PinnedDate.prototype = RealDate.prototype;
    PinnedDate.now = function () { return __pinnedNow; };
    PinnedDate.parse = RealDate.parse;
    PinnedDate.UTC = RealDate.UTC;
    Date = PinnedDate;
})(Date);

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
