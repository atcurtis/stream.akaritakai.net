# Preparing media

The server plays HLS: a video cut into short segments, usually in several qualities so that each viewer gets one
their connection can keep up with. An ordinary video file has to be converted first.

Each film has its own folder in `mediaRootDir`:

```
media/
  holiday-film/
    metadata.json      describes the film
    stream.m3u8        lists the qualities
    s0/                the best quality
      stream.m3u8
      d00000.ts ...
    s1/                a lower quality
      stream.m3u8
      d00000.ts ...
```

The folder's name is what you use to start the film, so keep it short and without spaces.

## Convert a video

This uses [FFmpeg](https://ffmpeg.org/) to make a 720p and a 360p version. Run it in the folder that contains
`media`:

```bash
mkdir -p media/holiday-film
ffmpeg -i input.mp4 \
  -filter_complex "[0:v]split=2[a][b];[a]scale=-2:720[v720];[b]scale=-2:360[v360]" \
  -map "[v720]" -map 0:a -map "[v360]" -map 0:a \
  -c:v libx264 -preset veryfast \
  -b:v:0 3000k -maxrate:v:0 3300k -bufsize:v:0 6000k \
  -b:v:1 800k -maxrate:v:1 880k -bufsize:v:1 1600k \
  -force_key_frames "expr:gte(t,n_forced*4)" \
  -c:a aac -b:a 128k -ac 2 \
  -f hls -hls_time 4 -hls_playlist_type vod \
  -hls_segment_filename "media/holiday-film/s%v/d%05d.ts" \
  -master_pl_name stream.m3u8 \
  -var_stream_map "v:0,a:0 v:1,a:1" \
  "media/holiday-film/s%v/stream.m3u8"
```

The video must have sound; for a silent one, leave out the two `-map 0:a`, the `-c:a` line, and the `,a:0` and `,a:1`.

## Describe it

Find the film's length in seconds:

```bash
ffprobe -v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 input.mp4
```

Then write `media/holiday-film/metadata.json`:

```json
{
  "name": "Holiday Film",
  "playlist": "media/holiday-film/stream.m3u8",
  "duration": 180000,
  "live": false
}
```

| Field | Meaning |
|---|---|
| `name` | The title viewers see. Without one, they see the folder's name. |
| `playlist` | Where the main `.m3u8` is: a path on this server, starting with `media/`, or a full `https://` address. |
| `duration` | The length in **milliseconds**: the number of seconds times 1000. The server stops the stream when this much has played, so too small a number cuts the end off. |
| `live` | `true` for a live broadcast, `false` for a recording. |

Use only these fields, plus an optional `thumb`. Any other one makes the film fail to load.

New films appear on the dashboard straight away; no restart is needed.

## Live broadcasts

Set `"live": true`, leave `duration` out, and point `playlist` at the HLS playlist your encoder keeps
up to date. The server doesn't take in video itself. A live stream has no position or seek time, and runs until you stop
it.
