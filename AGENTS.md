# Working on DoAI

Short rules for coding agents. They come from an audit of tool calls in this project, in which agents spent most of their waiting time on a few habits. Use the Java that Stata supplies for every command below.

## Pick the short command

| Task | Command |
|---|---|
| Check an edit | `java -XX:TieredStopAtLevel=1 -XX:+UseSerialGC tools/Quick.java` and, if you like, the names of some test groups |
| Before a commit | `java Build.java test`, which compiles everything and builds the JAR |
| Check many do-files, or compare two versions of DoAI | `java tools/CheckMany.java --against=OLD.jar FOLDER` |
| Ask Stata about many small do-files | `java tools/RunDo.java --out=NEWFOLDER FOLDER` |

- Do not start Stata or Java once for each file. The start takes longer than the work.
- Put all the files of one question into one call. Do not write a new runner for a task in this table.

## Wait for the end, not for a time

- Run a job of more than about a minute in the background and go on with other work. If your tools tell you when a job ends, rely on that.
- If they do not, wait for the process itself, with a limit: `Wait-Process -Id N -Timeout 600` in PowerShell, or `wait` in a Unix shell.
- Do not use a fixed sleep and then look. It is too long when the job is done early, and too short when it is not.
- Before you start a job, check that the same job is not running already.

## Search a small folder

- Name the narrowest folder that can hold the answer, such as `src/doai`. Do not search everything above this repository, where data, films and old builds can lie.
- Use `rg` or your search tool instead of reading every file in a shell loop.

## Measure speed fairly

- Run the old and the new version in turns, in one call, and say how busy the computer was.
- Do not run a speed test next to other tests. Stop when the answer is clear, not after a fixed number of rounds.

## Never save time on these

- A fast check does not replace `java Build.java test`.
- If a result from `RunDo` looks odd, run that do-file again with `--alone`.
