// Runs before each script: replaces the Java ScriptStorage bound as `localStorage` with the standard Storage
// API over the state store, the variables shown on the dashboard's Variables tab. Written in ES5 for Rhino;
// a Proxy adds property access (localStorage.name = 'value', delete localStorage.name, Object.keys(...)).
localStorage = (function (store) {
  'use strict';

  // Java strings reach scripts as Java objects; hand scripts real JavaScript strings.
  function text(value) {
    return value === null || value === undefined ? null : String(value);
  }

  // What gets stored. Dates are stored as ISO-8601, unlike a browser, so new Date(stored) gives the same
  // moment back whatever the server's time zone; an invalid Date has no ISO form and stays 'Invalid Date'.
  function stored(value) {
    if (value instanceof Date && !isNaN(value.getTime())) {
      return value.toISOString();
    }
    return String(value);
  }

  function requireArgs(args, count, method) {
    if (args.length < count) {
      throw new TypeError("Failed to execute '" + method + "' on 'Storage': " + count + ' argument'
          + (count > 1 ? 's' : '') + ' required, but only ' + args.length + ' present.');
    }
  }

  function keys() {
    var names = store.keys();
    var list = [];
    for (var i = 0; i < names.length; i++) {
      list.push(String(names[i]));
    }
    return list;
  }

  var api = {};
  function define(name, value) {
    Object.defineProperty(api, name, {value: value, writable: false, enumerable: false, configurable: true});
  }

  define('getItem', function (key) {
    requireArgs(arguments, 1, 'getItem');
    return text(store.getItem(String(key)));
  });
  define('setItem', function (key, value) {
    requireArgs(arguments, 2, 'setItem');
    store.setItem(String(key), stored(value));
  });
  define('removeItem', function (key) {
    requireArgs(arguments, 1, 'removeItem');
    store.removeItem(String(key));
  });
  define('clear', function () {
    store.clear();
  });
  define('key', function (index) {
    requireArgs(arguments, 1, 'key');
    var i = Number(index) >>> 0;
    var names = keys();
    return i < names.length ? names[i] : null;
  });
  Object.defineProperty(api, 'length', {
    get: function () {
      return store.length();
    },
    enumerable: false,
    configurable: true
  });

  function isApi(name) {
    return typeof name !== 'string' || Object.prototype.hasOwnProperty.call(api, name);
  }

  return new Proxy(api, {
    get: function (target, name) {
      if (isApi(name)) {
        return target[name];
      }
      var value = api.getItem(name);
      return value === null ? undefined : value;
    },
    set: function (target, name, value) {
      if (!isApi(name)) {
        api.setItem(name, value);
      }
      return true;
    },
    deleteProperty: function (target, name) {
      if (!isApi(name)) {
        api.removeItem(name);
      }
      return true;
    },
    has: function (target, name) {
      return isApi(name) ? name in target : store.contains(name);
    },
    // Only the variables: the API's own properties are configurable, so they may be left out.
    ownKeys: function () {
      return keys();
    },
    getOwnPropertyDescriptor: function (target, name) {
      if (isApi(name)) {
        return Object.getOwnPropertyDescriptor(target, name);
      }
      // Listing properties must not count as access, or clear() would delete everything listed.
      var value = text(store.peek(name));
      return value === null ? undefined
          : {value: value, writable: true, enumerable: true, configurable: true};
    }
  });
})(localStorage);
