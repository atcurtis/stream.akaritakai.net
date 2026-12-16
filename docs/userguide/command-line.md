# Command line

The program that runs the server can also control one that is already running. It finds the port and the API key
in the same configuration file:

```bash
bin/xtreme -f config.json stream start holiday-film
```

Or give them yourself:

```bash
bin/xtreme --port 8080 --apiKey choose-a-long-random-key chat enable
```

Other users of the computer may be able to see a key given this way, so prefer the file. `--host` controls a server on
another computer; the key is then sent unencrypted, so use it only on a network you trust. It is safer to
[run commands on the server's own machine](installing.md#https-for-others-http-for-yourself).

Options before the command, such as `-f`, `--port`, `--apiKey` and `--host`, must stay before it.

## Server

| Command | What it does |
|---|---|
| `run` | Starts the server |
| `run --emojisFile emoji.json` | Uses this emoji file instead of the one in the configuration |
| `run --sslMedia true` | Serves films over [HTTPS](installing.md#https) as well |
| `health` | Checks that a server answers |
| `time` | Shows the server's clock |

## Stream

| Command | What it does |
|---|---|
| `stream start holiday-film` | Starts a film, by its folder name |
| `stream pause` | Pauses it |
| `stream resume` | Continues it |
| `stream stop` | Stops it |
| `stream prefetch holiday-film` | Loads the first segments into the cache; see [StreamPrefetch](scheduling.md#built-in-jobs) |

`start` and `resume` take `--delay` (how long to wait) and `--seekTime` (where in the film to begin); `prefetch` takes
`--seekTime`. Give seconds, `90`, or a length of time, `PT1M30S`:

```bash
bin/xtreme -f config.json stream start --delay 60 --seekTime PT1M30S holiday-film
```

`start` and `resume` also take `--startAt`, the time to begin:

```bash
bin/xtreme -f config.json stream start --startAt 19:00 holiday-film
```

Give one of:

- a time of day on a 24-hour clock, `19:00` or `19:00:30`, in the time zone of the computer you run the command on. If
  that time has passed, it means tomorrow;
- a time from now, `PT5M`;
- a date and time with its time zone, `2027-01-01T19:00:00Z` or `2027-01-01T19:00:00-08:00`.

With both `--startAt` and `--delay`, the delay is added to the time.

## Chat

| Command | What it does |
|---|---|
| `chat enable` | Turns chat on |
| `chat disable` | Turns chat off and deletes its messages |
| `chat clear` | Deletes the messages and leaves chat on |
| `chat write Host "Welcome to the show"` | Posts a message as Host |
| `chat cmd Host /fortune` | Runs a chat command as Host |
| `chat setemoji wave https://example.com/wave.png` | Saves the picture as the emoji `:wave:`, like the dashboard's [Emojis tab](running-a-stream.md#emojis) |

## If it fails

The exit status is 0 when the command worked. When it didn't, a long error appears, with the reason in its
`Caused by` line:

| It mentions | Meaning |
|---|---|
| `Connection refused` | No server is running on that port |
| `response code: 401` | The API key is wrong |
| `response code: 409` | It doesn't fit what is going on, such as starting a film while one plays, or turning on chat that is on |
| `unable to find valid certification path` | With `--sslApi true`: Java doesn't trust the server's [certificate](installing.md#https). With the one the server makes for itself, [use HTTP on the same machine](installing.md#https-for-others-http-for-yourself) instead. |
| `FileNotFoundException` | No such film, or its `metadata.json` can't be read |
