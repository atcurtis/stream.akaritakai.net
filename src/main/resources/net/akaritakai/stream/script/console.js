// Runs before each script: replaces the Java ScriptConsole bound as `console` with the standard console API,
// writing to the script's log. Written in ES5 for Rhino. No method throws because of its arguments, and the
// methods that make no sense on a server do nothing.
console = (function (sink) {
  'use strict';

  var counts = {};
  var timers = {};
  var indent = '';
  var slice = Array.prototype.slice;
  var has = Object.prototype.hasOwnProperty;

  function isJava(value) {
    try {
      return typeof value === 'object' && value !== null && typeof value.getClass === 'function';
    } catch (e) {
      return false;
    }
  }

  // One value as a browser console would show it: strings as they are, objects and arrays as JSON.
  function show(value) {
    try {
      if (typeof value === 'string') {
        return value;
      }
      if (value === undefined) {
        return 'undefined';
      }
      if (value === null || typeof value !== 'object' || isJava(value)) {
        return String(value);
      }
      if (value instanceof Error) {
        return value.stack ? String(value) + '\n' + value.stack : String(value);
      }
      var json = JSON.stringify(value);
      return json === undefined ? String(value) : json;
    } catch (e) {
      try {
        return String(value);
      } catch (e2) {
        return '[unprintable]';
      }
    }
  }

  function integer(value) {
    var n = Number(value);
    return isNaN(n) ? 'NaN' : String(n < 0 ? Math.ceil(n) : Math.floor(n));
  }

  // Joins the arguments with spaces; a leading string is a format string with %s %d %i %f %o %O %c and %%.
  function format(args) {
    try {
      var parts = [];
      var next = 0;
      if (typeof args[0] === 'string') {
        next = 1;
        parts.push(args[0].replace(/%([sdifoOc%])/g, function (match, spec) {
          if (spec === '%') {
            return '%';
          }
          if (next >= args.length) {
            return match;
          }
          var value = args[next++];
          switch (spec) {
            case 'd':
            case 'i':
              return integer(value);
            case 'f':
              return String(Number(value));
            case 'c':
              return '';
            default:
              return show(value);
          }
        }));
      }
      for (; next < args.length; next++) {
        parts.push(show(args[next]));
      }
      return parts.join(' ');
    } catch (e) {
      return '[unprintable]';
    }
  }

  function emit(level, message) {
    try {
      sink.emit(level, indent ? indent + message.split('\n').join('\n' + indent) : message);
    } catch (e) {
      // Logging must never fail the script.
    }
  }

  function logAt(level) {
    return function () {
      emit(level, format(slice.call(arguments)));
    };
  }

  function label(value) {
    return value === undefined ? 'default' : show(value);
  }

  function elapsed(name) {
    var ms = sink.now() - timers[name];
    return name + ': ' + Math.round(ms * 1000) / 1000 + ' ms';
  }

  function noop() {
  }

  return {
    log: logAt('info'),
    info: logAt('info'),
    debug: logAt('debug'),
    warn: logAt('warn'),
    error: logAt('error'),
    table: logAt('info'),
    dir: logAt('info'),
    dirxml: logAt('info'),

    trace: function () {
      var message = arguments.length ? format(slice.call(arguments)) : 'console.trace';
      var frames = [];
      try {
        // The first frame is this function; the rest are the script's.
        frames = String(new Error().stack || '').split('\n').filter(function (line) {
          return /\S/.test(line);
        }).slice(1);
      } catch (e) {
        // No stack available.
      }
      emit('trace', frames.length ? message + '\n' + frames.join('\n') : message);
    },

    assert: function (condition) {
      if (condition) {
        return;
      }
      var detail = format(slice.call(arguments, 1));
      emit('error', detail ? 'Assertion failed: ' + detail : 'Assertion failed');
    },

    count: function (value) {
      var name = label(value);
      counts[name] = (has.call(counts, name) ? counts[name] : 0) + 1;
      emit('info', name + ': ' + counts[name]);
    },

    countReset: function (value) {
      var name = label(value);
      if (has.call(counts, name)) {
        counts[name] = 0;
      } else {
        emit('warn', "Count for '" + name + "' does not exist");
      }
    },

    time: function (value) {
      var name = label(value);
      if (has.call(timers, name)) {
        emit('warn', "Timer '" + name + "' already exists");
      } else {
        timers[name] = sink.now();
      }
    },

    timeLog: function (value) {
      var name = label(value);
      if (!has.call(timers, name)) {
        emit('warn', "Timer '" + name + "' does not exist");
        return;
      }
      var data = slice.call(arguments, 1);
      emit('info', elapsed(name) + (data.length ? ' ' + format(data) : ''));
    },

    timeEnd: function (value) {
      var name = label(value);
      if (!has.call(timers, name)) {
        emit('warn', "Timer '" + name + "' does not exist");
        return;
      }
      emit('info', elapsed(name));
      delete timers[name];
    },

    group: function () {
      if (arguments.length) {
        emit('info', format(slice.call(arguments)));
      }
      indent += '  ';
    },

    groupCollapsed: function () {
      if (arguments.length) {
        emit('info', format(slice.call(arguments)));
      }
      indent += '  ';
    },

    groupEnd: function () {
      indent = indent.slice(2);
    },

    clear: noop,
    profile: noop,
    profileEnd: noop,
    timeStamp: noop
  };
})(console);
