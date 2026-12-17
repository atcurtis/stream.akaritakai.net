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
   - **Start At**: the time of day to start, in your own time zone, as a 24-hour time such as `09:00` or `21:00`. A
     time that has passed today means tomorrow.
4. Press **Start Stream**.

While a film plays, **Pause Stream** stops it for everyone. **Resume Stream** continues from the same point, or from
another **Seek Time**, and can have a Delay or Start At too. To skip within a film, pause it and resume with the seek
time you want.

**Stop Stream** ends it. Otherwise a recorded film ends by itself. Only one film can play at a time, so stop one before
starting the next.

## Chat

**Enable Chat** opens the chat and **Disable Chat** closes it, which also deletes its messages. The chat keeps the
latest 500. To clear it and leave it open, use the [command line](command-line.md#chat).

The **Chat Log** tab shows the messages. Hold the pointer over a time to see the address a message came from.

## Emojis

On the **Emojis** tab you can add your own emoji: type a name with its colons and no spaces, such as `:popcorn:`, and the address of
an image, then press **Update**. To change one, click it in the list and edit it. To remove one, click it and press
**Delete**. They are shown 28 pixels high, so small square images look best.

Emoji from `emojisFile` are set again at every start, so change those in the file.

## Keeping an eye on things

| Tab | What it shows |
|---|---|
| Stream Status | What is playing, its position or countdown, whether chat is on, and the server's memory use, uptime and version |
| Viewers | Everyone with the page open: address, nick, window size, whether the page is visible, full screen or muted, and their video quality, bandwidth, jitter, estimated position and offset; see below |
| Server Log | The server's log as it happens |

### Comparing viewers

Each viewer's page reports once a second, but not all at the same moment, and some reports take longer to arrive. So
the Viewers tab doesn't show the positions as they were reported. It shows an estimate of where each viewer is *now*,
worked out for the same moment in every row, so you can compare the rows with each other. Viewers whose clocks are
wrong are estimated correctly too.

| Column | What it means |
|---|---|
| Position | Where the viewer's playback is now, as an estimate. Blank if they aren't playing, or if their browser doesn't report it, as with Safari's own player. |
| Offset | How far that is ahead of (`+`) or behind (`-`) where the stream should be. Blank for a live stream, or when nothing is running. |
| Jitter | How much longer than the quickest one the viewer's recent reports took to arrive: the average, and the worst. High jitter means an uneven connection, and a less exact estimate. Blank until there are enough reports to tell. |

Everyone's offset should be small and about the same. A slow connection to the server makes a viewer look slightly
further behind than they are, usually by a fraction of a second. One viewer lagging, with a low bandwidth, has a slow
connection; everyone lagging points to the server or its connection.

A viewer that stays more than 2 seconds out, ahead or behind, jumps to where the stream should be after about
3 seconds, skipping whatever it missed. It tries again if it falls behind again, but less and less often, so that a
slow connection isn't kept jumping and buffering. A viewer can turn this off with the
[Sync box](watching.md#the-video) above the chat, so a large steady offset may be their choice.

If a viewer's reports stop, their position moves on for 3 seconds and then stands still. Someone who leaves stays on
the Viewers tab for up to a minute.

The **Scheduling** and **Script** tabs have their own pages: [Scheduling](scheduling.md) and [Scripting](scripting.md).
