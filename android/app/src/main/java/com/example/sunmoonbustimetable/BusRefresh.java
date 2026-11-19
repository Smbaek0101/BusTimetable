package com.example.sunmoonbustimetable;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

final class BusRefresh<T> {
    private static final long INTERVAL_MILLIS = 60_000;
    private static final int LOADING = 0;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final DataCallback<T> callback;
    private final IntConsumer showSeconds;
    private final Runnable tick = this::updateCountdown;

    private Callable<T> query;
    private boolean active;
    private boolean running;
    private boolean refreshPending;
    private long requestVersion;
    private long nextRefreshAt;

    BusRefresh(DataCallback<T> callback, IntConsumer showSeconds) {
        this.callback = callback;
        this.showSeconds = showSeconds;
    }

    void setQuery(Callable<T> newQuery) {
        query = newQuery;
        requestVersion++;
        if (active) requestRefresh();
    }

    void start() {
        if (active) return;
        active = true;
        requestRefresh();
    }

    void stop() {
        active = false;
        requestVersion++;
        refreshPending = false;
        main.removeCallbacks(tick);
    }

    void refreshNow() {
        if (active && !running) requestRefresh();
    }

    /** 서버 실시간 알림으로 새로 고칠 때: 불러오는 중이면 끝난 뒤 한 번 더 */
    void refreshFromEvent() {
        if (active) requestRefresh();
    }

    void close() {
        stop();
        worker.shutdown();
    }

    private void requestRefresh() {
        if (query == null) return;
        main.removeCallbacks(tick);
        showSeconds.accept(LOADING);
        if (running) {
            refreshPending = true;
            return;
        }

        running = true;
        refreshPending = false;
        nextRefreshAt = SystemClock.elapsedRealtime() + INTERVAL_MILLIS;
        long version = requestVersion;
        Callable<T> currentQuery = query;
        worker.execute(() -> runQuery(version, currentQuery));
    }

    private void runQuery(long version, Callable<T> currentQuery) {
        try {
            T result = currentQuery.call();
            main.post(() -> complete(version, result, null));
        } catch (Exception error) {
            main.post(() -> complete(version, null, error));
        }
    }

    private void complete(long version, T result, Exception error) {
        running = false;
        if (!active) return;
        if (refreshPending) {
            requestRefresh();
            return;
        }
        if (version != requestVersion) return;

        if (error == null) {
            callback.onSuccess(result);
        } else {
            callback.onError(error);
        }
        updateCountdown();
    }

    private void updateCountdown() {
        if (!active) return;
        long remaining = nextRefreshAt - SystemClock.elapsedRealtime();
        if (remaining <= 0) {
            requestRefresh();
            return;
        }
        int seconds = (int) ((remaining + 999) / 1000);
        showSeconds.accept(seconds);
        main.postDelayed(tick, remaining - (seconds - 1) * 1000L);
    }
}
