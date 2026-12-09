# 0002 The activity does not clear the cache directory

Status: Accepted

## Context
`MainActivity` can be destroyed while foreground work runs: rotation, task
removal, or Android reclaiming the UI process. The analysis and TTS services
outlive the activity on purpose and keep model delegates, copied input files
and temporary audio in `application.cacheDir`.

## Decision
`MainActivity.onDestroy` never clears `cacheDir`. Android owns cache eviction;
each service operation deletes the temporary files it created.

## Consequences
Clearing the directory there raced the services and made a resumable analysis
fail with missing files.
