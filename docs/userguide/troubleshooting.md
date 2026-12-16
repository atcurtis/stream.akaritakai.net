# Troubleshooting

Start with the server log: on the dashboard's **Server Log** tab, or in the terminal the server runs in.

## The server

| Problem | Check |
|---|---|
| It stops at once, saying `mediaRootDir is missing` | Set it to the folder that holds your films. |
| `listen failed` in the log | Another program uses the port. Change `port`, or `sslPort` for HTTPS; `-1` turns HTTPS off. |
| It stops with an error about `sslCertFile` or `sslKeyFile` | Set both, or neither. The error says which file is missing, can't be read, or doesn't match the other. |
| It stops with `Missing -----BEGIN PRIVATE KEY-----` | The key in `sslKeyFile` is protected by a password, or isn't a PEM private key. |
| Every page is "not found" | Remove `webRootDir` from the configuration, unless a [CDN](installing.md#web-pages-from-a-cdn) serves the pages. |
| The page is completely empty | The address needs `/index.html` at the end. |
| The browser warns about the certificate | The server made its own. [Give it a proper one](installing.md#https), or use a reverse proxy. |
| My jobs, variables and scripts are gone | The server was started from another folder. They are in `data.db` in the folder it was started from before. |

## The dashboard

| Problem | Check |
|---|---|
| "Unauthorized", and empty tabs | Wrong API key. Press **Reset API Key** on the Actions tab. |
| Start Stream is stuck on "Starting..." | Reload the page and leave **Start At** empty; it doesn't work in this version. |
| "already running" | Stop the current film first. |
| A film isn't in the list | It needs a folder in `mediaRootDir` with a `metadata.json` in it. If that file can't be read, the film is left out, and the server log says why, such as a missing comma or an unknown field. The list shows 15 at most, so search for it. |
| It works directly but not through the proxy | The [proxy's rules](installing.md#behind-a-reverse-proxy). |

## Watching

| Problem | Check |
|---|---|
| The film has started but the picture stays black | Open the film's `playlist` address in a browser. If that is "not found", correct `playlist` in `metadata.json`. If the page is HTTPS, the media must be too; see [HTTPS](installing.md#https). |
| It stops before the end | `duration` is too small. It is in milliseconds. |
| No sound | The browser started the film muted; use the player's mute button. |
| It stutters for some viewers | Their connection is slower than your lowest quality. Add [a lower one](media.md#convert-a-video). |
| It stutters for everyone | Your server's connection can't keep up: each viewer needs the full bit rate of the quality they watch. |
| Stays on "Waiting for the stream to go live" although a film plays | The proxy doesn't pass WebSockets through for `/stream/status`. |

## Scheduling and scripts

| Problem | Check |
|---|---|
| A trigger fired at the wrong hour | Its time zone. New triggers start out with America/Los_Angeles. |
| A trigger fired but nothing happened | **Recent Firings** shows the error. Often something was already playing, or chat was already on. |
| Nothing fires any more | All four job slots may be in use; look for "running" on the Jobs tab. Check for paused triggers too. |
| A job is "unavailable" | It was made by another version of the server. Upgrade, or delete the job. |
| "JobDataMap values must be Strings" in the log | A script passed a value that isn't plain text; wrap it in [`String(...)`](scripting.md#running-other-jobs). |
| `fetch` gives status 401 | The site isn't in [`scriptFetch.allowlist`](installing.md#scripts). |
| A script stops after a minute | The **Timeout** on the Script tab. Jobs have no time limit. |

## Reporting a problem

Open an [issue](https://github.com/atcurtis/stream.akaritakai.net/issues) with the server's version, from the **Stream
Status** tab, and the part of the log that shows the problem. Issues are public: first remove viewers' addresses and
chat messages, your API key, and any webhook address.
