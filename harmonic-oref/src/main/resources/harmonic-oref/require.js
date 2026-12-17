// The little of Node that oref0 needs, for QuickJS: CommonJS `require` over files
// the app defines by path, `console` and `process.stderr` into one capped log, and
// `global`. Oref0.kt evaluates this first, then defines every file with __define.
var global = globalThis;

var __log = [];
var __logLimit = 400;
function __write() {
    if (__log.length >= __logLimit) return;
    var parts = [];
    for (var i = 0; i < arguments.length; i++) {
        var a = arguments[i];
        parts.push(typeof a === 'object' ? JSON.stringify(a) : String(a));
    }
    __log.push(parts.join(' '));
}
var console = { log: __write, error: __write, warn: __write, info: __write, debug: __write };
var process = { env: {}, stderr: { write: __write }, stdout: { write: __write } };

var __modules = {};
var __cache = {};
// What a bare name means: the one file of each library that is vendored.
var __packages = {
    'lodash': 'oref0/node_modules/lodash/lodash.js',
    'moment': 'oref0/node_modules/moment/moment.js',
    'moment-timezone': 'oref0/node_modules/moment-timezone/moment-timezone.js',
    'should': 'oref0/node_modules/should/should.js'
};

function __define(path, factory) {
    __modules[path] = factory;
}

function __normalize(path) {
    var out = [];
    path.split('/').forEach(function (part) {
        if (part === '..') out.pop();
        else if (part !== '.' && part !== '') out.push(part);
    });
    return out.join('/');
}

function __resolve(from, name) {
    if (__packages[name]) return __packages[name];
    if (name.charAt(0) !== '.') throw new Error('Cannot find module ' + name + ' from ' + from);
    var base = __normalize(from.split('/').slice(0, -1).join('/') + '/' + name);
    var tries = [base, base + '.js', base + '/index.js'];
    for (var i = 0; i < tries.length; i++) {
        if (__modules[tries[i]]) return tries[i];
    }
    throw new Error('Cannot find module ' + name + ' from ' + from);
}

function __require(from, name) {
    // lodash's per-method files (oref0 asks for 'lodash/endsWith') are the same
    // functions as the whole library's, which is the one file vendored.
    if (name.indexOf('lodash/') === 0) return __require(from, 'lodash')[name.slice('lodash/'.length)];
    var path = __resolve(from, name);
    if (__cache[path]) return __cache[path].exports;
    var module = { exports: {} };
    __cache[path] = module;
    __modules[path].call(module.exports, module.exports, function (n) { return __require(path, n); }, module, path);
    return module.exports;
}
