// Mirrors the server's VariableCodec.encode rules so bad input is caught before it is sent.

export const VARIABLE_TYPES = ['string', 'number', 'boolean', 'json'];
const NUMBER = /^-?\d+(\.\d+)?([eE][+-]?\d+)?$/;

export function validateVariable(type, text) {
  const value = text == null ? '' : String(text);
  switch (type) {
    case 'string':
      return {ok: true};
    case 'number':
      return NUMBER.test(value.trim()) ? {ok: true} : {ok: false, message: `Not a number: ${value}`};
    case 'boolean':
      return ['true', 'false'].includes(value.trim()) ? {ok: true} : {ok: false, message: 'Enter true or false'};
    case 'json':
      try {
        JSON.parse(value);
        return {ok: true};
      } catch (e) {
        return {ok: false, message: `Not valid JSON: ${e.message}`};
      }
    default:
      return {ok: false, message: `Cannot set a value of type: ${type}`};
  }
}
