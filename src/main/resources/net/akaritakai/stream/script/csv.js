// Runs before each script: replaces the Java ScriptCsv bound as `CSV` with CSV.parse and CSV.stringify, which
// work like JSON.parse and JSON.stringify. Written in ES5 for Rhino.
CSV = (function (csv) {
  'use strict';

  function option(options, name, fallback) {
    return options && options[name] !== undefined && options[name] !== null ? options[name] : fallback;
  }

  function character(options, name, fallback, method) {
    var value = String(option(options, name, fallback));
    if (value.length !== 1 || value === '\r' || value === '\n') {
      throw new TypeError('CSV.' + method + ': ' + name + ' must be a single character other than a line break');
    }
    return value;
  }

  function settings(options, method) {
    var delimiter = character(options, 'delimiter', ',', method);
    var quote = character(options, 'quote', '"', method);
    if (delimiter === quote) {
      throw new TypeError('CSV.' + method + ': delimiter and quote must differ');
    }
    return {delimiter: delimiter, quote: quote};
  }

  // Java arrays and strings reach scripts as Java objects; hand scripts real JavaScript ones.
  function strings(javaRow) {
    var row = [];
    for (var i = 0; i < javaRow.length; i++) {
      row.push(String(javaRow[i]));
    }
    return row;
  }

  function parse(text, options) {
    var s = settings(options, 'parse');
    var parsed = csv.parse(String(text), s.delimiter, s.quote, Boolean(option(options, 'skipEmptyLines', true)));
    if (parsed.error() !== null) {
      throw new Error('CSV.parse: ' + String(parsed.error()));
    }
    var javaRows = parsed.rows();
    var rows = [];
    for (var r = 0; r < javaRows.length; r++) {
      rows.push(strings(javaRows[r]));
    }
    if (!option(options, 'header', false)) {
      return rows;
    }
    var names = rows.length > 0 ? rows[0] : [];
    var objects = [];
    for (var o = 1; o < rows.length; o++) {
      var object = {};
      for (var c = 0; c < names.length; c++) {
        object[names[c]] = c < rows[o].length ? rows[o][c] : '';
      }
      objects.push(object);
    }
    return objects;
  }

  function text(value) {
    return value === null || value === undefined ? '' : String(value);
  }

  function stringify(rows, options) {
    var s = settings(options, 'stringify');
    if (!Array.isArray(rows)) {
      throw new TypeError('CSV.stringify: rows must be an array of arrays or of objects');
    }
    var columns = option(options, 'columns', null);
    var objects = false;
    for (var i = 0; i < rows.length; i++) {
      if (rows[i] === null || typeof rows[i] !== 'object') {
        throw new TypeError('CSV.stringify: row ' + i + ' is not an array or an object');
      }
      objects = objects || !Array.isArray(rows[i]);
    }
    if (objects && columns === null) {
      columns = rows.length > 0 ? Object.keys(rows[0]) : [];
    }
    var lines = [];
    if (columns !== null && option(options, 'header', true)) {
      lines.push(columns.map(text));
    }
    for (var r = 0; r < rows.length; r++) {
      var row = rows[r];
      if (Array.isArray(row)) {
        lines.push(row.map(text));
      } else {
        lines.push(columns.map(function (name) {
          return text(row[name]);
        }));
      }
    }
    return String(csv.format(lines, s.delimiter, s.quote, String(option(options, 'newline', '\n'))));
  }

  var api = {};
  Object.defineProperty(api, 'parse', {value: parse, enumerable: false});
  Object.defineProperty(api, 'stringify', {value: stringify, enumerable: false});
  return api;
})(CSV);
