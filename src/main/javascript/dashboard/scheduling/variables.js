// Mirrors the server's VariableCodec.encode rules so bad input is caught before it is sent.

export const VARIABLE_TYPES = ['string', 'number', 'boolean', 'json'];
const NUMBER = /^-?\d+(\.\d+)?([eE][+-]?\d+)?$/;
const LONG_MAX = 9223372036854775807n;

export function validateVariable(type, text) {
  const value = text == null ? '' : String(text);
  switch (type) {
    case 'string':
      return {ok: true};
    case 'number':
      if (!NUMBER.test(value.trim())) {
        return {ok: false, message: `Not a number: ${value}`};
      }
      if (/^-?\d+$/.test(value.trim()) && (BigInt(value.trim()) > LONG_MAX || BigInt(value.trim()) < -LONG_MAX - 1n)) {
        return {ok: false, message: `Whole number out of range: ${value}`};
      }
      return {ok: true};
    case 'boolean':
      return ['true', 'false'].includes(value.trim()) ? {ok: true} : {ok: false, message: 'Enter true or false'};
    case 'json':
      try {
        const parsed = JSON.parse(value);
        return parsed !== null && typeof parsed === 'object'
          ? {ok: true} : {ok: false, message: 'JSON value must be an object or array'};
      } catch (e) {
        return {ok: false, message: `Not valid JSON: ${e.message}`};
      }
    default:
      return {ok: false, message: `Cannot set a value of type: ${type}`};
  }
}
