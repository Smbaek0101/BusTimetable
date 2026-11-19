package com.example.sunmoonbustimetable;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

final class BusRefresh<T> {
    interface Callback<T> extends DataCallback<T> {
        void onLocal(T result);
        void onUnavailable(T result);
    }

    interface Query<T> {
        void run(Callback<T> result) throws Exception;
    }

    private static final long INTERVAL_MILLIS = 60_000;
    private static final int LOADING = 0;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Callback<T> callback;
    private final IntConsumer showSeconds;
    private final Runnable tick = this::updateCountdown;

    private Query<T> query;
    private boolean active;
    private boolean running;
    private long requestVersion;
    private long nextRefreshAt;

    BusRefresh(Callback<T> callback, IntConsumer showSeconds) {
        this.callback = callback;
        this.showSeconds = showSeconds;
    }

    void setQuery(Query<T> newQuery) {
        query = newQuery;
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
        running = false;
        main.removeCallbacks(tick);
    }

    void refreshNow() {
        if (active && !running) requestRefresh();
    }

    void close() {
        stop();
        worker.shutdown();
    }

    private void requestRefresh() {
        if (query == null) return;
        main.removeCallbacks(tick);
        showSeconds.accept(LOADING);
        running = true;
        nextRefreshAt = SystemClock.elapsedRealtime() + INTERVAL_MILLIS;
        long version = ++requestVersion;
        Query<T> currentQuery = query;
        worker.execute(() -> runQuery(version, currentQuery));
    }

    private void runQuery(long version, Query<T> currentQuery) {
        try {
            currentQuery.run(new Callback<T>() {
                @Override
                public void onLocal(T result) {
                    main.post(() -> {
                        if (active && version == requestVersion) callback.onLocal(result);
                    });
                }

                @Override
                public void onSuccess(T result) {
                    main.post(() -> complete(version, () -> callback.onSuccess(result)));
                }

                @Override
                public void onUnavailable(T result) {
                    main.post(() -> complete(version, () -> callback.onUnavailable(result)));
                }

                @Override
                public void onError(Exception error) {
                    main.post(() -> complete(version, () -> callback.onError(error)));
                }
            });
        } catch (Exception error) {
            main.post(() -> complete(version, () -> callback.onError(error)));
        }
    }

    private void complete(long version, Runnable deliver) {
        if (!active || version != requestVersion) return;
        running = false;
        deliver.run();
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
