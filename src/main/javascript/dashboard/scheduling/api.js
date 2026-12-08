import axios from 'axios';

/** POSTs to a dashboard API route with the stored API key; resolves to the response body. */
export function post(store, path, body = {}) {
  return axios.post(path, {key: store.state.apiKey.apiKey, ...body}).then(response => response.data);
}

/** The useful part of a failed request's message (the server appends a stack trace after "Reason:"). */
export function errorMessage(error) {
  const data = error && error.response && error.response.data;
  if (typeof data === 'string' && data.length > 0) {
    const lines = data.split('\n');
    const reasonAt = lines.findIndex(line => line.includes('Reason:'));
    if (reasonAt >= 0 && lines.length > reasonAt + 1) {
      return lines[reasonAt].replace(/\s*Reason:\s*$/, '') + ': ' + lines[reasonAt + 1].replace(/^[\w.$]+(Exception|Error):\s*/, '');
    }
    return lines[0];
  }
  return (error && error.message) || String(error);
}
