// Runs before each script: replaces the Java ScriptFetch bound as `fetch` with the standard fetch() API.
// Written in ES5 for Rhino. The request is made synchronously, so the returned Promise is already settled;
// its callbacks run once the script's last line has run. Only sites on the server's scriptFetch.allowlist
// are fetched; others get a 401 response. Scripts must be trusted: they can still reach Java directly.
fetch = (function (client) {
  'use strict';

  // Java strings reach scripts as Java objects; hand scripts real JavaScript strings.
  function text(value) {
    return value === null || value === undefined ? null : String(value);
  }

  function readOnly(target, name, value) {
    Object.defineProperty(target, name, {value: value, writable: false, enumerable: true, configurable: false});
  }

  function headersOf(result) {
    var headers = {};
    Object.defineProperty(headers, 'get', {
      value: function (name) {
        return text(result.header(String(name)));
      }
    });
    Object.defineProperty(headers, 'has', {
      value: function (name) {
        return result.header(String(name)) !== null;
      }
    });
    return headers;
  }

  function responseOf(result) {
    var body = text(result.body());
    var used = false;
    var status = Number(result.status());
    var response = {};

    function consume() {
      if (used) {
        return Promise.reject(new TypeError("Failed to execute 'text' on 'Response': body stream already read"));
      }
      used = true;
      return Promise.resolve(body === null ? '' : body);
    }

    readOnly(response, 'status', status);
    readOnly(response, 'statusText', text(result.statusText()));
    readOnly(response, 'ok', status >= 200 && status < 300);
    readOnly(response, 'url', text(result.url()));
    readOnly(response, 'redirected', Boolean(result.redirected()));
    readOnly(response, 'headers', headersOf(result));
    Object.defineProperty(response, 'bodyUsed', {
      get: function () {
        return used;
      },
      enumerable: true
    });
    readOnly(response, 'text', function () {
      return consume();
    });
    readOnly(response, 'json', function () {
      return consume().then(function (value) {
        return JSON.parse(value);
      });
    });
    return response;
  }

  function headerList(headers) {
    var list = [];
    if (headers !== undefined && headers !== null) {
      for (var name in headers) {
        if (Object.prototype.hasOwnProperty.call(headers, name)) {
          list.push(String(name), String(headers[name]));
        }
      }
    }
    return list;
  }

  return function fetch(input, init) {
    try {
      if (arguments.length < 1) {
        throw new TypeError("Failed to execute 'fetch': 1 argument required, but only 0 present.");
      }
      var options = init || {};
      var method = options.method === undefined ? 'GET' : String(options.method);
      var body = options.body === undefined || options.body === null ? null : String(options.body);
      var result = client.fetch(String(input), method, headerList(options.headers), body);
      var error = text(result.error());
      if (error !== null) {
        return Promise.reject(new TypeError(error));
      }
      return Promise.resolve(responseOf(result));
    } catch (e) {
      return Promise.reject(e instanceof TypeError ? e : new TypeError(String(e && e.message ? e.message : e)));
    }
  };
})(fetch);
