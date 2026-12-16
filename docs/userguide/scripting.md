# Scripting

Scripts are small JavaScript programs that run on the server. Use one when the [built-in jobs](scheduling.md#built-in-jobs)
aren't enough: to choose the next film from a spreadsheet, say, or to announce it in chat and on Discord.

> Scripts are trusted completely: one can do anything the server's own user account can. Only run scripts you
> understand, and only give the API key to people you would let do that.

## Write and run one

![The Script tab: the editor above, the output below](images/dashboard-script.png)

On the dashboard's **Script** tab:

1. Type the script and press **Execute Script**. The output shows whether it worked, what it printed, and its result,
   which is the value of its last line.
2. Give it a name and press **Save**, or Ctrl-S. Saving isn't needed to run it, and running doesn't save it.

**Timeout** stops a script that takes too long. It starts at 60 seconds; leave it empty for no limit.

To run it on a schedule, save it, then on **Scheduling → Jobs** press **New script job** and choose it. Now you
can [make a trigger](scheduling.md#triggers) for that job. The job runs whatever version is saved at the time.

## Example: announce the film

```js
var title = interpolate('${localStorage:nextTitle:-the film}');

if (chat.isEnabled()) {
  scheduleManager.triggerIfExists('ChatSend', 'DEFAULT', {
    ChatMessageType: 'TEXT',
    nickname: 'Host',
    message: interpolate('Doors are open! Tonight: ${title}', {title: title})
  });
}
title
```

It reads the variable `nextTitle`, then runs the ChatSend job to post the message. The last line makes the title the
script's result, which you can see in **Recent Firings**.

## What a script can use

### Variables

`localStorage` holds the same variables as the dashboard's **Variables** tab, and works as it does in a browser:

```js
localStorage.setItem('nextFilm', 'holiday-film');
localStorage.screenings = Number(localStorage.screenings || 0) + 1;
localStorage.getItem('nextFilm')
```

Values come back as text, so use `Number(...)` before doing sums, and `JSON.stringify` and `JSON.parse` for anything
bigger. `localStorage.clear()` deletes every variable on the server, not only the script's own.

### Job data

`job` holds the job data from the job and its trigger: `job.get('city')`. It is empty on the Script tab.

### Text

| Function | Example |
|---|---|
| `interpolate(text, values)` | `interpolate('Hello ${place}', {place: 'World'})` gives `Hello World`. It also understands every [reference that job data does](scheduling.md#values-that-change), and `${job:name}` for job data. |
| `stripArticles(title)` | `stripArticles('The Holiday Film')` gives `Holiday Film` |
| `parseTitleNumber(title)` | `parseTitleNumber('Holiday Film IV')` gives `{title: 'Holiday Film', number: 4}`. Without a number at the end, the number is 1. |
| `CSV.parse(text, options)` | `CSV.parse('title,minutes\nHoliday Film,3', {header: true})` gives `[{title: 'Holiday Film', minutes: '3'}]`. Without `header`, each row is an array. |
| `CSV.stringify(rows)` | The reverse |

### Fetching from the web

`fetch` works as in a browser, but only for sites in the configuration's
[`scriptFetch.allowlist`](installing.md#scripts). Any other site gives a response with status 401. There is no `await`;
use `awaitSync` in its place:

```js
var response = awaitSync(fetch('https://api.example.com/films.json'));
if (!response.ok) {
  throw new Error('The film list answered ' + response.status);
}
var films = JSON.parse(awaitSync(response.text()));
localStorage.setItem('nextFilm', films[0].name);
```

### The stream

```js
streamer.getStatus()             // OFFLINE, ONLINE or PAUSE
streamer.getCurrentMediaName()   // the film's title, or null
streamer.getCurrentStreamName()  // its folder's name, or null
JSON.parse(streamer.getState())  // everything: position, times, length
streamer.pauseStream();
streamer.stopStream();
```

To start a film, run the StreamPlay job:

```js
scheduleManager.triggerIfExists('StreamPlay', 'DEFAULT', {
  streamName: 'holiday-film',
  startAt: 'PT5M'
});
```

### Running other jobs

`scheduleManager.triggerIfExists(name, group, data)` runs any job, as above. It returns at once, without waiting for the
job, and does nothing if there is no such job. The values in `data` must be plain text: if you build one by joining
pieces with `+`, wrap it in `String(...)`, or use `interpolate`.

### Chat, viewers and Discord

```js
chat.isEnabled()
chat.enableChat();
chat.clearChat();
telemetry.size()                        // how many people have the page open; see below
discord.post('The film starts soon!');  // needs discordWebhookUrl; at most 2000 characters
```

To post a chat message directly, without the ChatSend job:

```js
var ChatTypes = net.akaritakai.stream.models.chat.ChatMessageType;

chat.sendMessage(chat.chatSendRequestBuilder()
  .messageType(ChatTypes.TEXT)
  .nickname('Host')
  .message('Welcome!')
  .build());
```

Write the class's full name, as here. The short name `ChatMessageType` exists, but `ChatMessageType.TEXT` is
`undefined`. If you store the class in a variable, give the variable a different name, such as `ChatTypes`. Unlike the
ChatSend job, this stops the script with an error if chat is off.

`telemetry.size()` is the number that `/online` gives. Viewers aren't removed the moment they leave: each one expires
a minute after their browser last reported in. Expired viewers are cleared out as other viewers report, so when few or
none are left, the number can stay too high for longer.

`discord.post` returns `false` if no webhook is configured, and stops the script with an error if Discord refuses the
message.

### Waiting

```js
waitUntilTimeOfDay('18:55:00');
```

This waits until that time on the server's clock, tomorrow if it has passed today. Give hours, minutes **and** seconds.
A second argument is a function to call about once a second with the milliseconds left; if it returns `false`, the
waiting ends early.

The script keeps running while it waits, and the server runs [at most four jobs at once](scheduling.md#jobs). For
long waits, use a trigger.

### Printing

`console.log`, `console.warn` and `console.error` write to the server log. `print` writes to the log and to the output
on the Script tab.

## Reacting to events

A script can run when something happens, such as a film ending or a chat message arriving: save it, then make a trigger
for the **Script** job with **When** set to **On an event**. The
[list of events](scheduling.md#when-something-happens) says what `job` holds for each.

For example, for `Chat-Message`:

```js
if (String(job.get('message')) === '!next') {
  scheduleManager.triggerIfExists('ChatSend', 'DEFAULT', {
    ChatMessageType: 'TEXT',
    nickname: 'Host',
    message: interpolate('Next up: ${localStorage:nextTitle:-a surprise}')
  });
}
```

The script's own messages run it again, so always check the message first, as this does. Without that it
would answer itself forever.

Before version 0.9.3, scripts ran on chat events if they had the group `Chat` and the name `Message`, `enableChat`,
`disableChat` or `clearChat`. They now need a trigger, whatever their name.

## Good to know

- Scripts use ES6 syntax on [Rhino](https://github.com/mozilla/rhino), which has gaps. In a loop, use `let` rather than
  `const`: a `const` keeps the value from the first time round.
- To fail a job on purpose, `throw new Error('why')`. The message appears in Recent Firings.
- Interrupting a job stops its script. A `finally` block gets up to one second to tidy up.
