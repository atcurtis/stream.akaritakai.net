# Installing and configuring

## Install

You need a Java 25 runtime, with the `JAVA_HOME` environment variable pointing to it.

1. Download the `-bin` archive from the project's
   [releases](https://github.com/atcurtis/stream.akaritakai.net/releases) and unpack it. To build it yourself
   instead, see the [README](../../README.md#build-instructions); the same archives appear in `target/`.
2. Make a folder for your server's files. Start the server from this folder every time: it keeps its database,
   `data.db`, in the folder it is started from.
3. Put a `config.json` in it.

## A minimal configuration

```json
{
  "apiKey": "choose-a-long-random-key",
  "port": 8080,
  "mediaRootDir": "media"
}
```

- `apiKey` is the password for the dashboard and for everything else that controls the server. Anyone who has it
  can run scripts on your server, so make it long and random, and keep `config.json` private.
- `mediaRootDir` is the folder that holds your films; see [Preparing media](media.md). The server doesn't start
  without it, unless it [reads the list from Amazon S3](#films-described-in-amazon-s3).

Start it:

```bash
bin/xtreme -f config.json run
```

On Windows, use `bin\xtreme.bat`. Stop it with Ctrl-C.

Then open:

- `http://localhost:8080/index.html`, the page for viewers;
- `http://localhost:8080/dashboard.html`, the [dashboard](running-a-stream.md) for you.

Include `index.html` in the address you give people: the bare address shows an empty page. A
[reverse proxy](#behind-a-reverse-proxy) can tidy that up.

## All settings

### Network

| Setting | Default | Meaning |
|---|---|---|
| `port` | none | HTTP port. Always set it, here or with `--port`. |
| `sslPort` | 8443 | HTTPS port; `-1` turns HTTPS off. See [HTTPS](#https). |
| `sslCertFile`, `sslKeyFile` | none | Your own certificate and its private key. See [HTTPS](#https). |
| `bind` | `0.0.0.0` | Address to listen on. Use `127.0.0.1` when only a proxy on the same machine should connect. |
| `bindSsl` | same as `bind` | Address to listen on for HTTPS, if it should differ. See [HTTPS for others, HTTP for yourself](#https-for-others-http-for-yourself). |
| `webRootDir` | `/webroot` | Where the web pages are inside the program. Leave it out, unless you serve them [from a CDN](#web-pages-from-a-cdn). |
| `trustedProxies` | `["127.0.0.1", "::1"]` | The [reverse proxies](#behind-a-reverse-proxy) in front of the server, whose `X-Forwarded-For` header says who the viewer is. Each is an address, a range such as `10.0.0.0/8`, or a hostname, looked up when the server starts. `[]` means there is no proxy. |
| `pageText` | none | Titles for the pages and text for other placeholders in them. See [Page titles](#page-titles). |
| `logRequestInfo` | `false` | Logs every request with its headers. Useful when setting up a proxy. |
| `development` | `false` | For working on the program: lets web pages from other sites read the server's responses, and always reads films from `mediaRootDir`. |

### Films

| Setting | Default | Meaning |
|---|---|---|
| `mediaRootDir` | none | Folder of films, served at `/media/`. |
| `mediaProxy` | none | Other places to fetch media from; see [below](#fetching-media-from-another-server). |
| `proxyReadAhead` | 0 | How many video segments to fetch ahead. |
| `proxyHost`, `proxyPort` | none, 3128 | An HTTP proxy to use when fetching from `mediaProxy`, such as a local cache. |

### Chat

| Setting | Meaning |
|---|---|
| `emojisFile` | A JSON file of extra emoji, loaded each time the server starts. Names have no colons here: `{"popcorn": "https://example.com/popcorn.png"}` |
| `fortuneFiles` | A list of text files for the `/fortune` command. Put a line with only `%` between one saying and the next. Longer sayings come up more often. |

You can also manage emoji on the [dashboard](running-a-stream.md#emojis).

### Scheduler

| Setting | Default | Meaning |
|---|---|---|
| `schedulerThreads` | 4 | How many [jobs](scheduling.md#jobs) can run at once. The minimum is 4. Raise it if jobs start late because films, chat or waiting scripts take up the rest. |

### Scripts

| Setting | Meaning |
|---|---|
| `scriptFetch` | Which sites [scripts may fetch from](scripting.md#fetching-from-the-web). Without it, none. |
| `discordWebhookUrl` | The Discord webhook that scripts' `discord.post` sends to. Treat it as a password. |

`scriptFetch` is an object:

```json
"scriptFetch": {
  "allowlist": ["https://api.example.com", "https://data.example.org/v1/", "https://*.example.net"],
  "maxRedirects": 5,
  "connectTimeoutMs": 10000,
  "timeoutMs": 30000,
  "maxResponseBytes": 5242880
}
```

The numbers shown are the defaults. An entry may include the start of a path, and a host may begin with `*.` to
allow all of its subdomains, though not the domain itself.

`livePlaylistUrl` and `discordToken` are accepted too, but nothing uses them.

## Page titles

Browser tabs show "Stream" for the viewer page and "Stream dashboard" for the dashboard. To use your own, set
`pageText`:

```json
"pageText": {
  "viewerTitle": "Movie Night",
  "dashboardTitle": "Movie Night dashboard"
}
```

Restart the server after changing it. A browser that has the page cached can keep the old title for up to two hours.

The pages hold placeholders such as `${viewerTitle:-Stream}`, where the text after `:-` is the default. If you
[build the server](../../README.md#build-instructions) yourself, you can add placeholders of your own to
`index.html` and `dashboard.html` and give them text in `pageText`. The text is shown as written: HTML in it is
not interpreted.

## HTTPS

Unless `sslPort` is `-1`, the server also listens for HTTPS. If you don't give it a certificate, it makes a new one
for itself at each start, which browsers warn about. That will do for a trial. For real use, either put the server
[behind a reverse proxy](#behind-a-reverse-proxy) that has a proper certificate, or give the server one:

```json
"sslPort": 8443,
"sslCertFile": "/etc/letsencrypt/live/stream.example.com/fullchain.pem",
"sslKeyFile": "/etc/letsencrypt/live/stream.example.com/privkey.pem"
```

- Both are PEM files. `sslCertFile` holds the server's certificate first, then any intermediate ones. The key in
  `sslKeyFile` must not be protected by a password, so make sure only the server's user account can read it.
- Set both or neither. The server won't start if one is missing, can't be read, or if the key belongs to a different
  certificate; the error names the setting at fault.
- The files are read only at startup, so restart the server after renewing the certificate.

When viewers use the built-in HTTPS directly:

- By default, films requested over HTTPS are redirected to plain HTTP, which browsers may refuse to mix into a
  secure page. Start the server with `run --sslMedia true` to serve them over HTTPS.
- `--sslApi true`, given before `run`, makes the server accept dashboard and command requests only over HTTPS.
  [Commands](command-line.md) then need `--sslApi true` too, and work only if Java trusts the certificate and `--host`
  is the name in it. They don't accept the certificate that the server makes for itself.

### HTTPS for others, HTTP for yourself

Commands don't accept the certificate that the server makes for itself, and over plain HTTP from another computer
they would send the API key unencrypted. You can avoid both problems by keeping plain HTTP inside the machine, and
letting everyone else connect by HTTPS:

```json
"port": 8080,
"bind": "127.0.0.1",
"sslPort": 8443,
"bindSsl": "0.0.0.0"
```

```bash
bin/xtreme -f config.json run --sslMedia true
```

- Run [commands](command-line.md) on the server's own machine, as usual. They use HTTP, and the key never crosses the
  network.
- Viewers, and you with the dashboard, use `https://` and port 8443. With the server's own certificate, browsers warn
  first, and again after each restart.
- `--sslMedia true` is needed: without it, films are redirected to the HTTP port, which viewers can't reach.
- Leave out `--sslApi true`. It would stop commands from working over HTTP.

`bindSsl` can also be one of the machine's addresses, to listen only there.

## Behind a reverse proxy

The server has no limits on who can watch, and the API key travels with every dashboard request. On the open
internet, run it behind a web server that handles HTTPS, and set `bind` to `127.0.0.1`.

The proxy has to:

- send `/` to `/index.html`;
- pass WebSocket connections through for `/chat`, `/stream/status` and `/telemetry`;
- add an `X-Forwarded-For` header, so that the server knows viewers' addresses. Apache does this by itself.

The server believes `X-Forwarded-For` only from the addresses in `trustedProxies`, which by default is the same
machine. It reads the header from the end, past each trusted proxy, so an address a viewer puts in the header
themselves is never used. If the proxy runs on another machine, or there is more than one (a CDN in front of
Apache, say), list them all. Ranges are written like `173.245.48.0/20`, the form CDNs publish theirs in. A
`*.example.com` entry isn't accepted: a name can't be checked from an address.

If your proxy lets through only listed addresses, these are the ones:

| For | Let through |
|---|---|
| Viewers | `/index.html`, `/assets/`, `/media/`, `/time`, and the three WebSockets above |
| The dashboard | All of those, `/dashboard.html`, and POST requests under `/stream/`, `/chat/`, `/telemetry/`, `/quartz/`, `/script/`, `/state/`, `/log/` and `/server/` |
| Monitoring | `/health`, which answers `OK` |

Don't let the proxy hold back (buffer) `/log/fetch`, `/server/status` or `/quartz/events`. Each is one long
response that keeps the dashboard up to date.

If only you use the dashboard, consider letting only your own network reach the addresses in its row that
viewers don't need.

## Web pages from a CDN

The web pages are inside the program, and the server finds them by itself. If a CDN (content delivery network)
serves them instead, you can stop the server from serving its own copy by setting `webRootDir` to a folder that
doesn't exist, such as `"/none"`.

- Give the CDN the files from `target/generated-resources/webroot`, which [building the server](../../README.md#build-instructions)
  creates. Replace them whenever you update the server.
- The pages look for the server at the address they were loaded from. So the CDN has to pass everything else on to
  your server, WebSockets included, like the [proxy above](#behind-a-reverse-proxy).

## Fetching media from another server

`mediaProxy` makes the server pass requests on to another one, so that viewers get everything from one address:

```json
"mediaProxy": {
  "/media/*": "https://media.example.com/"
},
"proxyReadAhead": 3
```

Here `/media/holiday-film/stream.m3u8` is fetched from
`https://media.example.com/media/holiday-film/stream.m3u8`: the path stays the same, and the `*` is needed.
Files that exist in `mediaRootDir` are used first. `metadata.json` files are still read from `mediaRootDir`, not
through the proxy.

`proxyReadAhead` pays off when a cache sits in between (`proxyHost`). As a segment is requested, the server
asks for the one that many places further on, so it is in the cache in time. This works for segments
named as in [Preparing media](media.md#convert-a-video), in folders `s0` to `s3`. It is also how many segments
[prefetching](scheduling.md#built-in-jobs) loads, so prefetching does nothing useful while it is 0.

The server doesn't check the other server's HTTPS certificate.

## Films described in Amazon S3

With `"awsDirectory": true`, the server reads each film's `metadata.json` from an S3 bucket, at
`media/<name>/metadata.json`, rather than from `mediaRootDir`. Set `awsRegion`, `awsAccessKey`, `awsSecretKey` and
`awsBucketName` as well. Only the descriptions are read this way; each film's `playlist` must be an address that
viewers' browsers can reach. `development` must be off.

## Files the server keeps

| File | What it holds |
|---|---|
| `data.db` | Jobs, triggers, variables, scripts, extra emoji and the firing history. Back this up. |
| `data.db.<date and time>.bak` | A copy made at startup. It is deleted if all is well, and kept if a new version changed the database's layout or the server failed to start. |
| `logback.xml` | Yours, and optional: a [Logback](https://logback.qos.ch/manual/configuration.html) file that replaces the standard logging. |

What is playing, whether chat is on, and the chat messages are only in memory. After a restart nothing is playing and
chat is off.

## Upgrading

Stop the server, unpack the new version, and start it from the same folder as before. To go back to the older version,
stop the server and, if a `.bak` file was kept, put it back as `data.db`.
