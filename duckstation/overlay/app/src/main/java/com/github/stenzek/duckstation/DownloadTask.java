package com.github.stenzek.duckstation;

/** Common control surface for the resumable data downloads shown in the launcher. */
public interface DownloadTask {
    /** Starts the worker (or resumes from the artifacts left by an earlier run). */
    void start();

    boolean isRunning();

    boolean isPaused();

    void togglePause();

    /** Stops the worker but keeps every partial file so the next run can resume. */
    void stop();

    /** User-initiated cancel: stops the network phase but keeps partial files for a later resume. */
    void cancel();

    /** Explicitly removes the unfinished files and saved progress. */
    void discard();

    String key();

    int percent();

    long downloaded();

    long total();

    double speed();
}
