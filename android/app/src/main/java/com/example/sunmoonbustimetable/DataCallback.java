package com.example.sunmoonbustimetable;

public interface DataCallback<T> {
    void onSuccess(T data);
    void onError(Exception error);
}
