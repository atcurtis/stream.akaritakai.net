# Running a stream

Open `/dashboard.html` on your server, type your API key and press **Set API Key**. The browser remembers the key, so
on a shared computer press **Reset API Key** on the Actions tab when you finish.

The dashboard accepts any key here. If it was wrong, you see "Unauthorized" and the tabs stay empty: reset it and try
again.

## Start a film

![The Actions tab, with one film listed and the form to start it](images/dashboard-actions.png)

1. On the **Actions** tab, press **Enable Chat** if you want chat.
2. Click a film in the list. The box above it searches names and titles, and shows up to 15.
3. Fill in the options you want:
   - **Seek Time**: where in the film to begin, as seconds, `mm:ss` or `hh:mm:ss`.
   - **Delay**: how many seconds to wait. Viewers see a countdown, and their browsers load the beginning meanwhile,
     so a delay of 30 or more helps everyone start smoothly.
4. Press **Start Stream**.

> **Start At doesn't work in this version.** If you fill it in, Start Stream gets stuck on
> "Starting..."; reload the page to recover. Use Delay, or [schedule the film](scheduling.md) for an exact time.

While a film plays, **Pause Stream** stops it for everyone. **Resume Stream** continues from the same point, or from
another **Seek Time**, and can have a Delay too. To skip within a film, pause it and resume with the seek time you want.

**Stop Stream** ends it. Otherwise a recorded film ends by itself. Only one film can play at a time, so stop one before
starting the next.

## Chat

**Enable Chat** opens the chat and **Disable Chat** closes it, which also deletes its messages. The chat keeps the
latest 500. To clear it and leave it open, use the [command line](command-line.md#chat).

The **Chat Log** tab shows the messages. Hold the pointer over a time to see the address a message came from.

## Emojis

On the **Emojis** tab you can add your own emoji: type a name with its colons, such as `:popcorn:`, and the address of
an image, then press **Update**. To change one, click it in the list and edit it. To remove one, click it and press
**Delete**. They are shown 28 pixels high, so small square images look best.

Emoji from `emojisFile` are set again at every start, so change those in the file.

## Keeping an eye on things

| Tab | What it shows |
|---|---|
| Stream Status | What is playing, its position or countdown, whether chat is on, and the server's memory use, uptime and version |
| Viewers | Everyone with the page open: address, nick, window size, whether the page is visible, full screen or muted, and their video quality, bandwidth and position |
| Server Log | The server's log as it happens |

Someone who leaves stays on the Viewers tab for up to a minute.

Everyone's position on the Viewers tab should be close together. One viewer lagging, with a low bandwidth, has a slow
connection; everyone lagging points to the server or its connection.

The **Scheduling** and **Script** tabs have their own pages: [Scheduling](scheduling.md) and [Scripting](scripting.md).
