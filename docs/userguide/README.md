# User's guide

This server plays a video to a group of people at the same moment, with a chat beside it. A host picks
what plays and when; everyone watching sees the same point in the film.

![The viewer page: the video on the left, the chat on the right](images/viewer-playing.png)

## For viewers

- [Watching and chatting](watching.md): the player, choosing a nick, chat commands and emoji.

## For hosts

1. [Installing and configuring](installing.md): run the server, every setting, and using a reverse proxy.
2. [Preparing media](media.md): turn a video file into something the server can play.
3. [Running a stream](running-a-stream.md): the dashboard, from starting a film to watching the server log.
4. [Scheduling](scheduling.md): start films, open chat and change variables at set times.
5. [Scripting](scripting.md): automate what the built-in jobs don't cover.
6. [Command line](command-line.md): control a running server from a terminal.
7. [Troubleshooting](troubleshooting.md): what to check when something doesn't work.

## The shortest path to a first stream

1. [Install the server](installing.md#install) and write a [minimal `config.json`](installing.md#a-minimal-configuration).
2. [Convert a video](media.md#convert-a-video) into the media folder and describe it in a `metadata.json`.
3. Start the server:

   ```bash
   bin/xtreme -f config.json run
   ```

4. Open `http://localhost:8080/dashboard.html`, enter your API key, and start the film from the **Actions** tab.
5. Send your viewers to `http://your-server:8080/index.html`.
