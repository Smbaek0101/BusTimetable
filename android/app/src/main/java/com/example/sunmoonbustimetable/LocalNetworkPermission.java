package com.example.sunmoonbustimetable;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.content.ContextCompat;

/**
 * Android 17(API 37)부터 앱이 사설망 주소(10.0.2.2, 192.168.x.x 등)의 서버에 접속하려면
 * "근처 기기 > 로컬 네트워크" 런타임 권한이 필요하다. 없으면 접속이 응답 없이 시간 초과된다.
 */
final class LocalNetworkPermission {

    static final String PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK";
    private static final int API_LEVEL = 37;

    private LocalNetworkPermission() {
    }

    /** 권한을 요청해야 하는지 (Android 17 미만이면 필요 없음) */
    static boolean isNeeded(Context context) {
        return Build.VERSION.SDK_INT >= API_LEVEL
                && ContextCompat.checkSelfPermission(context, PERMISSION) != PackageManager.PERMISSION_GRANTED;
    }
}
