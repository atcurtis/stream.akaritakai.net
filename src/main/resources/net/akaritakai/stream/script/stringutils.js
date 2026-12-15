// Runs before each script: Adds helpful functions for scripts

// Expands ${...} references in text exactly as job parameter values are expanded: ${localStorage:name},
// ${date:yyyy-MM-dd}, ${urlEncoder:...}, ${urlDecoder:...}, ${base64Encoder:...}, ${base64Decoder:...},
// ${epochTime:17:00} or ${epochTime:PT5M} (epoch milliseconds; here from now, in the server's time zone),
// ${durationMillis:PT1M30S} (a duration in milliseconds). Only here, ${job:name} is the job's parameter;
// ${name:-default} gives a default, references nest, and $${...} is a literal ${...}. Given values (an
// object, or a Java map such as job), a reference with no lookup name, ${place}, is that value as text:
// interpolate('Hello ${place}', {place: 'World'}). A null or undefined value counts as missing. Throws an
// Error when a reference can't be resolved and has no default.
var interpolate = (function (interpolator) {
    // values as a JSON object of text, for the Java side.
    function flatten(values) {
        var flat = {};
        function put(key, value) {
            if (value !== null && value !== undefined) {
                flat[String(key)] = String(value);
            }
        }
        if (typeof values.entrySet === 'function') {
            // A Java map, such as the job data.
            var entries = values.entrySet().iterator();
            while (entries.hasNext()) {
                var entry = entries.next();
                put(entry.getKey(), entry.getValue());
            }
        } else {
            for (var key in values) {
                if (Object.prototype.hasOwnProperty.call(values, key)) {
                    put(key, values[key]);
                }
            }
        }
        return JSON.stringify(flat);
    }

    return function interpolate(text, values) {
        if (text === null || text === undefined) {
            return text;
        }
        var result = interpolator.interpolate(String(text),
            values === null || values === undefined ? null : flatten(values));
        if (result.getError() !== null) {
            throw new Error(String(result.getError()));
        }
        // Java strings reach scripts as Java objects; hand scripts a real JavaScript string.
        return String(result.getValue());
    };
})(__interpolator);

function stripArticles(title) {
    return title.trim().replace(/^(?:a|an|the)\s+/i, '');
}

function parseTitleNumber(title) {
    const trimmed = title.trim();

    // Capture the base title (group 1) and trailing digits or Roman numerals (group 2)
    const match = trimmed.match(/^(.*?)\s+([IVXLCDM]+|\d+)$/i);

    if (!match) {
        return { title: trimmed, number: 1 };
    }

    const baseTitle = match[1].trim();
    const suffix = match[2];

    // If the suffix consists of standard digits, parse directly as an integer
    if (/^\d+$/.test(suffix)) {
        return {
            title: baseTitle,
            number: parseInt(suffix, 10)
        };
    }

    // Otherwise, convert the Roman numeral to an integer
    const roman = suffix.toUpperCase();
    const values = { I: 1, V: 5, X: 10, L: 50, C: 100, D: 500, M: 1000 };
    let total = 0;

    for (let i = 0; i < roman.length; i++) {
        // let, not const: Rhino assigns a const once per call, so in a loop it would keep the first value.
        let current = values[roman[i]];
        let next = values[roman[i + 1]];

        if (next && current < next) {
            total -= current;
        } else {
            total += current;
        }
    }

    return {
        title: baseTitle,
        number: total
    };
}

// Examples:
//console.log(parseTitleNumber("Rocky"));             // { title: "Rocky", number: 1 }
//console.log(parseTitleNumber("Rocky IV"));          // { title: "Rocky", number: 4 }
//console.log(parseTitleNumber("Toy Story 3"));       // { title: "Toy Story", number: 3 }
//console.log(parseTitleNumber("Final Fantasy XIV")); // { title: "Final Fantasy", number: 14 }
//console.log(parseTitleNumber("2001"));              // { title: "2001", number: 1 } (requires a base title before the space)
