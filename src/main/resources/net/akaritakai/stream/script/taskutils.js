/**
 * Pauses the script. Interrupting the job, or the Script tab's timeout, wakes it and ends the script.
 *
 * @param {number} ms - How long, in milliseconds
 */
function sleep(ms) {
    __tasks.sleep(ms);
}

/**
 * Blocks execution until the specified "HH:MM:SS" time of day,
 * running a callback function at the start of each loop iteration.
 *
 * @param {string} targetTimeStr - Time in "HH:MM:SS" 24-hour format (e.g., "14:30:00")
 * @param {function(number): (boolean|void)} [onTick] - Function called at the start of each iteration. Receives remainingMs. Return false to abort early.
 * @param {number} [pollIntervalMs=1000] - Max sleep chunk in ms
 */
function waitUntilTimeOfDay(targetTimeStr, onTick, pollIntervalMs) {
    pollIntervalMs = pollIntervalMs || 1000;

    var parts = targetTimeStr.split(':');
    var hours = parseInt(parts[0], 10);
    var minutes = parseInt(parts[1], 10);
    var seconds = parseInt(parts[2], 10);

    var now = new Date();
    var target = new Date(
        now.getFullYear(),
        now.getMonth(),
        now.getDate(),
        hours,
        minutes,
        seconds,
        0
    );

    if (target.getTime() <= now.getTime()) {
        target.setDate(target.getDate() + 1);
    }

    while (true) {
        var remainingMs = target.getTime() - Date.now();

        // Execute the callback at the start of the loop
        if (typeof onTick === 'function') {
            if (onTick(Math.max(0, remainingMs)) === false) {
                break; // Allow early exit if callback explicitly returns false
            }
            // recompute remaining time
            remainingMs = target.getTime() - Date.now();
        }

        if (remainingMs <= 0) {
            break;
        }

        var sleepTime = Math.min(remainingMs, pollIntervalMs);
        sleep(sleepTime);
    }
}

// Example usage:
//waitUntilTimeOfDay("14:30:00", function(remainingMs) {
//    print("Remaining seconds: " + Math.ceil(remainingMs / 1000));
//}, 1000);

function awaitSync(promise) {
    // Pass through non-promises (matches standard JS `await` behavior)
    if (!promise || typeof promise.then !== "function") {
        return promise;
    }

    let settled = false;
    let rejected = false;
    let outcome;

    promise.then(
        (value) => {
            outcome = value;
            settled = true;
        },
        (reason) => {
            outcome = reason;
            rejected = true;
            settled = true;
        }
    );

    __tasks.processMicrotasks();

    if (!settled) {
        throw new Error("Promise is still pending after draining microtasks.");
    }
    if (rejected) {
        throw outcome;
    }
    return outcome;
}
