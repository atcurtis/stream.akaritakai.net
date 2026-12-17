# Scheduling

The dashboard's **Scheduling** tab makes things happen at set times. It has three parts:

- a **job** is something the server can do, such as play a film;
- a **trigger** says when to run a job, and gives it its details, such as which film;
- a **variable** is a named value that jobs and scripts can read and change.

## Example: film night every Friday

![The Triggers tab with four weekly triggers](images/dashboard-triggers.png)

This opens chat at 18:30, shows a countdown from 18:50, starts the film at 19:00 and closes chat at 22:30.

1. On the **Variables** tab, press **Add** and create `nextFilm`, of type string, with the film's folder name as its
   value: `holiday-film`.
2. On the **Triggers** tab, press **New trigger** for each of these. Choose **Every week**, tick **FRI**, and pick your
   time zone, which starts out as America/Los_Angeles.

   | Trigger name | Job | Time | Job data |
   |---|---|---|---|
   | `friday-chat` | ChatEnable | 18:30 | |
   | `friday-film` | StreamPlay | 18:50 | `streamName` = `${localStorage:nextFilm}`<br>`startAt` = `19:00` |
   | `friday-chat-off` | ChatDisable | 22:30 | |

Each week, just change `nextFilm`. The screenshot also has a trigger that runs a
[script to announce the film](scripting.md#example-announce-the-film).

You can set the variable in advance as well: a trigger for the **SetVariables** job, set to **Once**, with job data
`nextFilm` = `another-film`. Let it fire well before the trigger that reads the variable; when two fire in the
same minute, either may go first.

## Built-in jobs

| Job | What it does | Job data |
|---|---|---|
| StreamPlay | Plays a film | `streamName`: the film's folder name (required)<br>`startAt`: when to start<br>`delay`: how long to wait<br>`seekTime`: where in the film to begin |
| StreamStop | Stops the stream | |
| StreamPrefetch | Loads a film's first segments into the cache. Useful only with [`proxyReadAhead`](installing.md#fetching-media-from-another-server); run it about 30 seconds before the film. | `streamName` (required)<br>`seekTime` |
| ChatEnable | Turns chat on | |
| ChatDisable | Turns chat off | |
| ChatSend | Posts a message | `ChatMessageType`: `TEXT`<br>`nickname`: the sender's name<br>`message`<br>(all required) |
| ChatCommand | Runs a chat command | `command`: such as `/fortune` (required)<br>`nickname` |
| SetVariables | Sets variables | Each row is a variable and its new value; the value `__delete__` removes it |
| Script | Runs a saved script | `scriptName` (required here)<br>`scriptGroup`<br>and anything else the script wants |
| DoesNothing | Nothing. For trying out triggers. | |

`startAt` is one of:

- a time of day on a 24-hour clock, `19:00` or `19:00:30`, in the trigger's time zone. If that time had passed when the
  trigger fired, it means tomorrow.
- a time from now: `PT5M`.

`delay` and `seekTime` are lengths of time. Write lengths of time as `PT30S` (30 seconds), `PT5M` (5 minutes) or
`PT1H2M3S`, or as a number of milliseconds.

StreamPlay runs until its film ends or is stopped. Interrupting the job stops the film.

StreamPlay fails if something is already playing, and ChatEnable fails if chat is already on.

## Values that change

Job data values can contain references, which are filled in when the job runs:

| Reference | Becomes |
|---|---|
| `${localStorage:nextFilm}` | The variable `nextFilm` |
| `${localStorage:nextFilm:-holiday-film}` | The variable, or `holiday-film` if there is none |
| `${date:yyyy-MM-dd}` | The date or time, in a [pattern of your choice](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/text/SimpleDateFormat.html) |
| `${epochTime:19:00}`, `${epochTime:PT5M}` | That time of day, or that long from now, as milliseconds since 1970 |
| `${durationMillis:PT1M30S}` | That length of time in milliseconds |
| `${urlEncoder:a b}`, `${urlDecoder:a+b}` | The text, encoded or decoded for use in a web address |
| `${base64Encoder:abc}`, `${base64Decoder:YWJj}` | The text, encoded or decoded as Base64 |
| `$${date:yyyy}` | Literally `${date:yyyy}` |

They can be nested: `${urlEncoder:${localStorage:nextTitle}}`. If a variable doesn't exist and you gave no default, the
job fails without doing anything.

## Triggers

**When** can be:

- **Once**, on a date and time that isn't in the past;
- **Every day** or **Every week**;
- **Cron**, for anything else, such as `0 0 17 ? * THU` for Thursdays at 17:00. The fields are second, minute, hour, day
  of the month, month and day of the week, in the
  [Quartz format](https://www.quartz-scheduler.org/documentation/quartz-2.3.0/tutorials/crontrigger.html); one of the two
  day fields must be `?`;
- **On an event**, when something happens rather than at a time; see [below](#when-something-happens).

A trigger can be paused, resumed, edited and deleted from the list. Click its name for details. Its name, group and job
can't be changed later. A one-time trigger disappears once it has fired.

If the server was off when a trigger was due, the trigger fires once as soon as the server is back. Missed
SetVariables triggers are all applied, in order.

### When something happens

Choose **On an event** to run a job each time one of these happens:

| Trigger | Fires when | Adds this job data |
|---|---|---|
| `Stream-ONLINE` | A film is started or resumed. With a delay or a start time, that is when the countdown begins. | The stream's details, below |
| `Stream-PAUSE` | The film is paused | The stream's details |
| `Stream-OFFLINE` | The film ends or is stopped | `status`, `live` |
| `Chat-Enable` | Chat is turned on | |
| `Chat-Disable` | Chat is turned off | |
| `Chat-Clear` | Chat is cleared, but left on | |
| `Chat-Message` | A message is posted | `nick`, `message`, `type` (`TEXT` or `EMOJI`) and `source` (the sender's address, if it has one) |
| `Server-Start` | The server has started | |
| `Server-Shutdown` | The server is shutting down. Its job has about 5 seconds to finish. | |

The stream's details are `status` (`ONLINE` or `PAUSE`), `live` (`true` or `false`), `mediaName` (the film's title),
`playlist`, `startTime` and, for recordings, `endTime`, `mediaDuration` and `seekTime`. Times look like
`2027-01-01T19:00:00Z`, and lengths like `PT1H30M`.

For example, to play a second film after each one, choose `Stream-OFFLINE`, the job StreamPlay and the job data
`streamName` = `second-film`. Pause the trigger when you want it to stop, as it also fires when the second film ends.

- The trigger takes the event's name, in the group `AUTO`, so each event can have one. To do several things, let it
  run a [script](scripting.md#reacting-to-events).
- Where the trigger's own job data has the same key as the event's, the trigger's wins.
- SetVariables turns all of the job data into variables, the event's included.
- A job that posts to chat fires `Chat-Message` again. Use a script that checks the message first, or it goes on
  forever.

## Jobs

On the **Jobs** tab:

- **Run** runs a job at once, with optional job data for that run only.
- **Pause** holds back all of a job's triggers until you press **Resume**.
- **Interrupt** appears on jobs that can be stopped partway. Interrupting ChatEnable turns chat off, and interrupting
  a script stops it.
- **New script job** makes a job from a [saved script](scripting.md).
- **New job (advanced)** makes one of any kind, with its own job data. A trigger's job data is added to the job's and wins
  where both have the same key.

The built-in jobs come back at the next start if you delete them.

The server runs at most four jobs at once, unless you raise
[`schedulerThreads`](installing.md#scheduler). ChatEnable counts as running for as long as chat stays on, StreamPlay for
as long as its film does, and a script while it is waiting, so leave room for the rest.

### Trying again after a failure

Give a job or trigger this job data and a failed run is repeated:

| Key | Value |
|---|---|
| `SchedulerRetryCount` | How many more times to try |
| `SchedulerRetryDelay` | Milliseconds to wait before each, from 500 to 300000. Without it, 5 seconds. |

A run that was interrupted, or that had a reference it couldn't fill in, isn't repeated.

## Variables

Variables have a type: string, number, boolean or json. They survive restarts, and scripts see the same values as
`localStorage`. Keep names short and without spaces.

## Did it work?

**Recent Firings** lists what has run, newest first, with how long it took and its result or error. A run usually has two
rows: FIRED, when it ran, and another saying what happened to the trigger afterwards. DELETE_TRIGGER there
is normal for something that was only to happen once.
