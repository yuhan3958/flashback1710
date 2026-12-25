# Phase I validation and measurements

## State comparisons in a development client

The opt-in JVM property `-Dflashback.validateNanos=65000000000` selects a target in nanoseconds when a replay opens. Choose an interior timestamp after a checkpoint, preferably between tick boundaries. The probe is synchronous, can be expensive and can invoke mod handlers multiple times. It returns the session to zero. No property means no validation captures or hashing.

The baseline advances the replay world from zero through the target. The probe advances past it and reverses, rewinds and advances again, then forces two independent world resets from the selected segment. Look for `Replay validation` in the log. Each comparison reports its hash on success or a mismatch count and up to 64 paths with both values. At the start or end there may be no earlier or later time to test. Without checkpoints, both resets use the initial snapshot.

`ReplayState` records the replay timestamp, next packet, dimension, seed, logical day and total time, daylight mode, weather, loaded chunk sections, biomes, tile NBT, entity type, profile, server positions, transforms, motion, runtime flags, mounts, player and inventory. It sorts paths by name, identifies chunks and tiles by coordinates and entities by ID, and retains list and slot order. NBT compounds have sorted, escaped keys. SHA-256 covers dense arrays, length-prefixed fields within each branch and finally the branch digests. Differences in block IDs or metadata identify the chunk and 16-block-high section. Generated entity UUIDs, redundant transform tags, hurt animation timers, spectator, camera and editor time overrides are excluded.

**Evidence boundary.** JVM tests exercise snapshots, NBT, journal ordering, clock arithmetic, the cursor, checkpoint restoration and file I/O. The development client stopped before the probe reported results. No Minecraft world equivalence or live tick latency result is claimed. The probe compares replay paths, not fidelity to the original server. V8 lacks a full player runtime snapshot and a separate daylight flag. Missing mod state, nondeterministic entity simulation, handler errors and client effects can still cause differences. Check the log for handler failures even on a hash match.

## Reproducible I/O workload

Use [ReplayIoBenchmark](../src/test/kotlin/me/yuhan8954/flashback/io/ReplayIoBenchmark.kt) unchanged on both revisions. For baseline `2c72169`, copy just this test source into the same test package in a separate checkout. With the project dependencies cached, use PowerShell in each checkout.

```powershell
$env:FBR_BENCH = '1'
.\gradlew.bat --offline --console=plain test --tests "*ReplayIoBenchmark" --info --rerun
Remove-Item Env:FBR_BENCH
```

The task option `--rerun` forces a fresh test result. Search for `BENCH ticks=1000`. The test uses the Java 8 test worker with a 512 MiB heap on Windows. It warms up with 100 batches, then measures three runs of 1,000 unpaced synthetic tick batches. Each submits 32 packets of 2,048 bytes, with eight static chunks, one checkpoint every 25 batches and a full anchor every 100. The replay contains 62.5 MiB of packet bodies. All six measured runs produced the same accumulated size and chunk count (240021056).

| Metric, median of three runs | Baseline | Phase I |
| --- | ---: | ---: |
| Producer batch p50 | 450 µs | 25 µs |
| Producer batch p99 | 18.033 ms | 6.680 ms |
| Worst single batch across all runs | 38.654 ms | 109.225 ms |
| Peak estimated pending queue | No queue | 67,107,904 B |
| Write through close | 1,142 ms | 1,004 ms |
| Recording throughput | 28,021 packets/s | 31,873 packets/s |
| Reader open and segment indexing | 439 ms | 376 ms |
| Sum of heap pool peaks during reading | 143 MiB | 111 MiB |
| Sequential iteration | 1.226 ms | 77.582 ms |
| Sequential throughput | 26.1M packets/s | 412k packets/s |
| Random seek p50 | 11 µs | 1,202 µs |
| Random seek p95 | 27 µs | 3,625 µs |

The producer timings measure writer calls including checkpoint submission, excluding world capture, packet encoding and Minecraft scheduling. The benchmark uses the defensive-copy public writer API and computes deltas on the caller for baseline compatibility. The recorder transfers newly captured chunk arrays and computes deltas on the worker. The unpaced workload filled the 64 MiB queue. Backpressure can produce long stalls even with lower median submission time. Queue bytes are estimates, excluding the worker baseline, current job and temporary buffers.

Open includes CRC validation, without editor or world setup. Sequential iteration visits payload sizes once. Baseline payloads are already resident at that point. Lazy playback reads, verifies and decodes on misses. Each of 200 seeks (Java Random seed 42) resolves a checkpoint and reads through the target packet, without applying Minecraft handlers. The synchronous reader trades higher access latency for lower retained data. Checkpoint chains with few anchors can still be expensive. The heap estimate sums independent JVM pool peaks after an explicit GC request, so it includes transient allocation and can overstate simultaneous use. Open times ranged from 311–592 ms and 372–457 ms respectively. These short, warm-filesystem samples do not establish a general startup speedup.

## Raw samples

| Revision | Producer p50 / p99 / max µs | Write / open ms | Sequential µs | Seek p50 / p95 µs | Peak MiB |
| --- | ---: | ---: | ---: | ---: | ---: |
| Baseline | 482 / 27716 / 38422 | 1413 / 311 | 1687 | 17 / 46 | 136 |
| Baseline | 450 / 10987 / 19565 | 857 / 592 | 1226 | 9 / 21 | 145 |
| Baseline | 367 / 18033 / 38654 | 1142 / 439 | 960 | 11 / 27 | 143 |
| Phase I | 32 / 10422 / 109225 | 1328 / 457 | 87892 | 1374 / 4892 | 145 |
| Phase I | 22 / 6680 / 38106 | 1004 / 376 | 72852 | 1148 / 2434 | 111 |
| Phase I | 25 / 1336 / 20852 | 813 / 372 | 77582 | 1202 / 3625 | 108 |
