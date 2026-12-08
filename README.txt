# CSC4320 / CSC6320 - Project 2: Concurrent Job Processing

Kate Ahn

## Contents

1. [Environment](#1-environment)
2. [Build](#2-build)
3. [Run](#3-run)
4. [Tests](#4-tests)
5. [File organisation](#5-file-organisation)
6. [Interruption policy](#6-interruption-policy)
7. [Known limitations](#7-known-limitations)

## 1. Environment

| Item     | Value                                             |
|----------|---------------------------------------------------|
| OS       | macOS 26.6.2 (build 25G83), Apple Silicon (arm64) |
| Language | Java                                              |
| JDK      | OpenJDK 25.0.1 (build 25.0.1+8-27)                |
| Seed     | 7                                                 |

No IDE is needed. Run every command below from the project root in a
terminal (zsh or bash).

## 2. Build

Clean build from source:

```sh
javac -d out/src src/*.java
javac -d out/checker checker/TraceChecker.java
```

Compiled classes go into `out/`, which is not part of the submission.

## 3. Run

### Smoke test

```sh
java -cp out/src SmokeTest
```

### Forced race (final counter is 1)

```sh
java -cp out/src RaceForced
```

### Repaired race (final counter is 2)

```sh
java -cp out/src RaceRepaired
```

### Queue program

```sh
java -cp out/src QueueMain <config file> <cv|sem> <output folder>
```

Example:

```sh
java -cp out/src QueueMain config/public.txt cv traces/cv/public
```

- The mode (`cv` or `sem`) is the second argument. It is not in the
  config file.
- `events.csv` is written into the output folder.
- The summary is printed to the terminal. Add
  `> <output folder>/summary.txt` to save it.

### Checker

```sh
java -cp out/checker TraceChecker <config file> <events.csv>
```

| Trace   | Output                                      | Exit status |
|---------|---------------------------------------------|-------------|
| Valid   | `PASS` with totals                          | 0           |
| Invalid | `FAIL <event number or EOF> <reason>`       | 1           |

## 4. Tests

> **Note:** these commands write into `traces/` and will overwrite the
> saved evidence. To rerun without touching it, replace `traces` with
> another folder name such as `rerun` in the commands below.

### 4.1 Valid cases, both modes

```sh
for m in cv sem; do
  for c in public personal tiny nowork few; do
    d=traces/$m/$c
    mkdir -p $d
    cp config/$c.txt $d/config.txt
    java -cp out/src QueueMain config/$c.txt $m $d > $d/summary.txt
  done
done
```

### 4.2 Stress, five runs per mode

```sh
for m in cv sem; do
  for r in 1 2 3 4 5; do
    d=traces/$m/stress/run$r
    mkdir -p $d
    cp config/stress.txt $d/config.txt
    java -cp out/src QueueMain config/stress.txt $m $d > $d/summary.txt
  done
done
```

### 4.3 Check every valid trace, saving the verdict and exit status

```sh
for d in traces/cv/* traces/sem/*; do
  for r in $d $d/run*; do
    [ -f $r/events.csv ] || continue
    java -cp out/checker TraceChecker $r/config.txt $r/events.csv \
      > $r/checker.txt
    echo "exit=$?" >> $r/checker.txt
  done
done
```

Expected: every `checker.txt` starts with `PASS` and ends with `exit=0`.

### 4.4 Invalid configurations (rejected before any worker starts)

```sh
mkdir -p traces/invalid
for f in config/invalid_*.txt; do
  n=$(basename $f .txt)
  java -cp out/src QueueMain $f cv traces/invalid/$n \
    > traces/invalid/$n.txt 2>&1
  echo "exit=$?" >> traces/invalid/$n.txt
done
```

Expected: each file holds a `Config error: ...` line and `exit=1`, and
no `events.csv` is created.

### 4.5 Corrupted traces (deliberate negative tests)

Duplicate ENQ, with seq renumbered:

```sh
d=traces/corrupted/duplicate_enq
mkdir -p $d
cp traces/cv/public/config.txt $d/config.txt
cp traces/cv/public/events.csv $d/original_events.csv
awk -F, 'BEGIN{OFS=","} NR==1{print;next} {n++; $1=n; print}
         NR==2{n++; $1=n; print}' $d/original_events.csv > $d/events.csv
java -cp out/checker TraceChecker $d/config.txt $d/events.csv \
  > $d/checker.txt
echo "exit=$?" >> $d/checker.txt
```

Wrong DONE result (757 changed to 758 in event 5):

```sh
d=traces/corrupted/wrong_result
mkdir -p $d
cp traces/cv/public/config.txt $d/config.txt
cp traces/cv/public/events.csv $d/original_events.csv
sed '6s/,757$/,758/' $d/original_events.csv > $d/events.csv
java -cp out/checker TraceChecker $d/config.txt $d/events.csv \
  > $d/checker.txt
echo "exit=$?" >> $d/checker.txt
```

Expected: both `checker.txt` files start with `FAIL` and end with
`exit=1`.

## 5. File organisation

### Top level

| Path         | Contents                                                    |
|--------------|-------------------------------------------------------------|
| `README.md`  | this file                                                   |
| `AI_USE.txt` | AI use disclosure                                           |
| `src/`       | the programs                                                |
| `checker/`   | the trace checker                                           |
| `config/`    | configuration files                                         |
| `traces/`    | saved runs, rejected configurations and corrupted traces    |
| `evidence/`  | program output, write-ups and investigations                |

`out/` (compiled classes) and `scratch/` are ignored by Git and are not
part of the submission.

### Source

| File                        | Contents                                         |
|-----------------------------|--------------------------------------------------|
| `src/SmokeTest.java`        | smoke test                                       |
| `src/RaceForced.java`       | forced race (final counter is 1)                 |
| `src/RaceRepaired.java`     | repaired race (final counter is 2)               |
| `src/JobQueue.java`         | the bounded job queue                            |
| `src/QueueMain.java`        | queue program, run in `cv` or `sem` mode         |
| `checker/TraceChecker.java` | trace checker. Independent of `src/`: it has its own copy of the configuration validation and uses nothing from `src/`. |

### Configurations

Valid configurations:

| File                  | seed | jobs | producers | consumers | capacity | delay_ms |
|-----------------------|-----:|-----:|----------:|----------:|---------:|---------:|
| `config/public.txt`   |    7 |    6 |         2 |         2 |        2 |        0 |
| `config/personal.txt` |    7 |  127 |         3 |         4 |        4 |        1 |
| `config/tiny.txt`     |    7 |   12 |         3 |         2 |        1 |        1 |
| `config/nowork.txt`   |    7 |    0 |         2 |         4 |        1 |        0 |
| `config/few.txt`      |    7 |    2 |         4 |         5 |        1 |        0 |
| `config/stress.txt`   |    7 | 2000 |         8 |         8 |        3 |        0 |

Invalid configurations. Each is `public.txt` with one fault, and the
rejection is saved in `traces/invalid/` under the same file name:

| File                               | Fault                   | Saved rejection                             |
|------------------------------------|-------------------------|---------------------------------------------|
| `config/invalid_capacity.txt`      | `capacity=0`            | `Config error: capacity out of range 1-64: 0` |
| `config/invalid_duplicate_key.txt` | `jobs=6` appears twice  | `Config error: duplicate key: jobs`         |
| `config/invalid_integer.txt`       | `jobs=six`              | `Config error: not an integer: jobs=six`    |
| `config/invalid_missing_key.txt`   | no `delay_ms` line      | `Config error: missing key: delay_ms`       |

All four end with `exit=1`.

### Traces

```text
traces/
├── <mode>/                    mode is cv or sem
│   ├── <case>/                public, personal, tiny, nowork, few
│   │   ├── config.txt         configuration used for that run
│   │   ├── events.csv         raw trace
│   │   ├── summary.txt        the summary fields printed by QueueMain
│   │   └── checker.txt        checker verdict line, then exit=<status>
│   └── stress/
│       └── runN/              five stress runs per mode, run1 to run5,
│                              each with the same four files as above
├── invalid/                   one file per invalid configuration, holding
│                              the rejection message and exit status
└── corrupted/
    └── <name>/                deliberate negative tests
        ├── config.txt             configuration of the source trace
        ├── original_events.csv    unmodified valid trace
        ├── events.csv             corrupted copy
        ├── checker.txt            FAIL verdict and exit status
        └── NOTE.txt               what was changed and why
```

Corrupted traces. Both start from `traces/cv/public/events.csv`:

| Folder                            | Change                                                         | Checker verdict                                   | Exit |
|-----------------------------------|----------------------------------------------------------------|---------------------------------------------------|-----:|
| `traces/corrupted/duplicate_enq/` | first ENQ of job 2 repeated as a new row 2, later seq renumbered | `FAIL 2 duplicate ENQ for job 2`                  |    1 |
| `traces/corrupted/wrong_result/`  | DONE result of job 2 at seq 5 changed from 757 to 758          | `FAIL 5 expected result 757 for job 2, found 758` |    1 |

### Evidence

All files are in `evidence/`.

Program output:

| File                       | Contents                               |
|----------------------------|----------------------------------------|
| `smoke_output.txt`         | smoke test output                      |
| `race_forced_output.txt`   | numbered trace of the forced race      |
| `race_repaired_output.txt` | output of the repaired race            |
| `race_explanation.txt`     | explanation of the race and its repair |

Debugging investigations:

| File                                    | Contents                                                           |
|-----------------------------------------|--------------------------------------------------------------------|
| `investigation1_header_check.txt`       | investigation 1 write-up: header check rejected every trace        |
| `investigation2_missing_file.txt`       | investigation 2 write-up: checker crashed on an unreadable file    |
| `investigation_missing_file_before.txt` | investigation 2: stack trace before the fix                        |
| `investigation_missing_file_after.txt`  | investigation 2: clean `FAIL config ...` line after the fix        |

Design and history:

| File             | Contents                 |
|------------------|--------------------------|
| `design.txt`     | one-page design and seed |
| `hand_trace.txt` | six-event hand trace     |
| `git_log.txt`    | Git history              |

## 6. Interruption policy

- `put` and `get` in `JobQueue` don't catch it; they pass it up to the
  worker.
- `main` declares `throws Exception`, so an interrupt during `join` ends
  the program with the exception.
- Nothing in the program interrupts a thread during a normal run.

## 7. Known limitations

- `QueueMain` prints a raw Java exception if the config path doesn't
  exist. The checker no longer does.
- Tested only on macOS with OpenJDK 25.0.1.
- The test loops need zsh or bash.
- No external timeout command was used; no required run hung.
