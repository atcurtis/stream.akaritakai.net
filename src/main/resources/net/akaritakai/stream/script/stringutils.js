// Runs before each script: Adds helpful functions for scripts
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
