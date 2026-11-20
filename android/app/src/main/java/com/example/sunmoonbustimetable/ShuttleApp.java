package com.example.sunmoonbustimetable;

import android.app.Application;

/** 앱 시작 시 한 번: 저장해 둔 서버 주소 읽기 (어느 화면에서 시작하든 적용되도록) */
public class ShuttleApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        ServerConfig.init(this);
    }
}
