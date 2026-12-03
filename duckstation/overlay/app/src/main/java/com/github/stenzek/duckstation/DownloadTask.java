package com.github.stenzek.duckstation;

/** Common control surface for the resumable data downloads shown in the launcher. */
public interface DownloadTask {
    boolean isRunning();

    boolean isPaused();

    void togglePause();

    /** Stops the worker but keeps every partial file so the next run can resume. */
    void stop();

    /** User-initiated cancel: stops and removes the unfinished files. */
    void cancel();

    String key();

    int percent();

    long downloaded();

    long total();

    double speed();
}
