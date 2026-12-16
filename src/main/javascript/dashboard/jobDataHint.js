// Shown wherever job data is edited; the server expands these when the job runs (see JobParameters.java).
export const JOB_DATA_HINT = 'Values may use ${localStorage:name} for a variable, ${date:yyyy-MM-dd}, '
    + '${epochTime:17:00} or ${epochTime:PT5M} for a time of day or a duration from now as epoch milliseconds, '
    + '${durationMillis:PT1M30S} for a duration in milliseconds, '
    + '${urlEncoder:…}, ${urlDecoder:…}, ${base64Encoder:…} or ${base64Decoder:…}; ${localStorage:name:-default} '
    + 'gives a default, and $${…} is a literal ${…}. A missing variable without a default fails the run.';

/** Starting rows for a job-data value's box, before it can be measured: one per line of the value, up to 8. */
export function valueRows(value) {
  return Math.min(8, String(value == null ? '' : value).split('\n').length);
}

/**
 * v-fit-content: a textarea grows to show its whole value, wrapped lines included, up to 8 lines; then it scrolls.
 * It can only be measured while visible, so until then the rows from valueRows apply.
 */
export const fitContent = {
  inserted: fit,
  componentUpdated: fit,
};

function fit(el) {
  if (!el.offsetParent) {
    return;
  }
  const style = getComputedStyle(el);
  const lineHeight = parseFloat(style.lineHeight) || 24;
  const border = el.offsetHeight - el.clientHeight;
  el.style.height = 'auto';
  el.style.height = Math.min(el.scrollHeight, lineHeight * 8 + parseFloat(style.paddingTop) + parseFloat(style.paddingBottom))
      + border + 'px';
}
