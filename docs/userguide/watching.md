# Watching and chatting

Open the address your host gave you. The video is on the left and the chat on the right; on a narrow
screen, such as a phone held upright, the chat moves below the video.

## The video

The host controls playback, so there is no pause button and no way to skip. If you arrive late you join
at the point everyone else has reached.

You can change the volume, mute, and go full screen. The player remembers your volume. During a recorded
film it also shows the title, the current position and the length.

If your video falls more than 2 seconds behind everyone else's, because your connection stalled for example, it jumps
to catch up and you miss that part. To carry on from where you were instead, clear the **Sync** box at the top right
of the chat. Tick it again to catch up. Your browser remembers the choice. Reloading the page, or the host pausing
and resuming, always brings you back in step.

| You see | It means |
|---|---|
| Waiting for the stream to go live | Nothing is playing yet. Leave the page open; it starts by itself. |
| The stream will start in 5:00 | The host has set a start time. |
| The stream has been paused | The host paused it. It continues by itself. |
| The stream has ended | That's all for now. |

**No sound?** Some browsers won't play sound until you have clicked on a page, so the video may start
muted. Use the player's mute button to turn the sound on.

## The chat

Chat appears when the host turns it on. Until then the panel says "Chat has been disabled".

To join in, type a nick and press Enter. A nick:

- is up to 25 letters, digits and underscores, and doesn't start with an underscore;
- can't be one somebody else is using, ignoring upper and lower case. If you leave, yours is kept for you
  for about a minute;
- belongs to one tab. A second tab needs a different nick, even in the same browser.

Click the pencil beside your nick to change it. The arrow at the top of the chat hides it, and an arrow in
the corner of the video brings it back.

Press Enter to send a message. Links starting with `http://` or `https://` become clickable. Times are
shown in your own time zone.

### Emoji

Click the smiley to pick an emoji, or type its name between colons, such as `:wave:`. Your host may have
added extra ones, which also work by name. Put a space on each side of the name of an extra emoji.

Each tab's nick has a colour. You keep yours if you change nick, and anyone who takes your old nick gets a
different one, so you can tell them apart.

### Commands

Type these as a message. Only you see the reply, except where noted.

| Command | What it does |
|---|---|
| `/help` | Lists some of the commands |
| `/me checks the ticket` | Shows everyone your text as a thought bubble |
| `/msg Robin see you there` | Sends a message that only Robin and you see |
| `/online` | Says how many tabs have the page open, so someone with two counts twice. Someone who leaves is still counted for about a minute, sometimes longer. |
| `/ping` | Replies "pong!", to check that chat works |
| `/ip` | Shows the address the server sees you at |
| `/version` | Shows the server's version |
| `/fortune` | Shows everyone a random saying, if the host has set any up |

`/msg` sends to whoever has the nick at that moment, in that tab. They keep the message if they change nick, and
nobody who takes the nick later can see it. If nobody has the nick, you are told so. It isn't secret from the host,
though: it is written to the server's log.

Other viewers never see your IP address; only the host does.

## What the host can see

While the page is open, it tells the server once a second how it is doing: your nick, your browser and
time zone, the sizes of your screen and window, whether the page is visible, full screen or muted, whether
chat is open, and the video quality, speed and position. The host sees most of this on the dashboard,
along with your IP address. Chat messages are logged with the address they came from.
