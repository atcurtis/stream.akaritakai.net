# Dumb ideas

Things the scheduler lets you do, and you shouldn't. If a change stops one from working, remove it from this
list, with condolences.

## The 56-year intermission

On a `StreamPlay` job:

```
delay = ${durationMillis:${epochTime:17:00}}
```

`epochTime` gives milliseconds, `durationMillis` accepts milliseconds, so nobody objects. The delay is the time
since 1970. Scheduled in 2026, the stream starts in 2083.

## Disco time

The same mistake the other way round:

```
startAt = ${epochTime:${durationMillis:PT5M}}
```

The film started at five past midnight UTC on 1 January 1970. Anyone tuning in now has missed the opening.

## The scenic route to "now"

```
startAt = -PT5M
delay = PT5M
```

The delay is added to the start time, so the two cancel out. You have configured nothing, with great care.

## Cron, but sad

On a job that always fails while running:

```
SchedulerRetryCount = 1000000
SchedulerRetryDelay = 300000
```

This is a five-minute repeating trigger that lasts about nine and a half years and considers every run a failure.
The job must fail by itself: one whose `${...}` references can't be expanded isn't retried.

## The world's slowest programming language

`SetVariables` jobs on cron triggers, reading and writing `${localStorage:...}`:

```
b = ${localStorage:a}
a = ${localStorage:c}
```

You have memory, assignment and string concatenation, at one instruction per trigger. Arithmetic is left to
the reader. Debugging is done by reading the trigger history.

## `if`, spelled "crash"

Give any job a parameter it doesn't read:

```
guard = ${localStorage:showTonight}
```

While the variable `showTonight` exists, the job runs. When it doesn't, the reference can't be expanded, so the run
fails before the job starts, and isn't retried. A `SetVariables` job arms it with any value and disarms it with
`__delete__`. The value doesn't matter: `false` also means yes.

The trigger history fills up with failures that mean "no, thank you", which is a fine place to hide a real one.

## Spoiler-proof scheduling

```
streamName = ${base64Decoder:Um9ja3kgSVY=}
```

The saved trigger doesn't show which film is next, except to people who do base64 in their heads. This is the
dangerous one, because it's almost a good idea.
