// Shown wherever job data is edited; the server expands these when the job runs (see JobParameters.java).
export const JOB_DATA_HINT = 'Values may use ${localStorage:name} for a variable, ${date:yyyy-MM-dd}, '
    + '${urlEncoder:…}, ${urlDecoder:…}, ${base64Encoder:…} or ${base64Decoder:…}; ${localStorage:name:-default} '
    + 'gives a default, and $${…} is a literal ${…}. A missing variable without a default fails the run.';
