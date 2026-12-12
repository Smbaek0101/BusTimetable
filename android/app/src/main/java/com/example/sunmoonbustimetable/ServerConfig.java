package com.example.sunmoonbustimetable;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 관리자 프로그램(소켓 서버) 접속 정보. (소켓 통신 명세서 2장)
 *
 * 서버 주소는 앱 안에서 바꿀 수 있다: 홈 화면 "선문대 셔틀" 제목(또는 로그인 화면 로고)을 길게 누름.
 * 바꾼 주소는 폰에 저장되므로 네트워크가 바뀌어도 다시 빌드할 필요가 없다.
 *   - 개발(에뮬레이터와 서버가 같은 PC): 10.0.2.2 (기본값)
 *   - 시연(서버가 다른 PC): 관리자 프로그램 [앱 연동 서버] 화면의 "이 PC 주소"
 */
public final class ServerConfig {

    public static final String DEFAULT_HOST = "10.0.2.2";
    public static final int PORT = 5050;

    public static final int PROTOCOL_VERSION = 1;
    public static final String APP_VERSION = "1.0";
    public static final int CONNECT_TIMEOUT_MS = 5_000;
    public static final int RESPONSE_TIMEOUT_MS = 10_000;
    // 에뮬레이터 가상 네트워크(10.0.2.2)는 약 20초 동안 오가는 데이터가 없으면 연결을 몰래 끊음 → 10초마다 PING
    public static final int PING_INTERVAL_MS = 10_000;
    public static final int RECONNECT_MAX_DELAY_SEC = 30;

    private static final String PREFS = "server_config";
    private static final String KEY_HOST = "host";

    private static volatile String host = DEFAULT_HOST;

    private ServerConfig() {
    }

    /** 앱 시작 때 저장된 서버 주소를 읽음 (ShuttleApp) */
    static void init(Context context) {
        host = prefs(context).getString(KEY_HOST, DEFAULT_HOST);
    }

    public static String getHost() {
        return host;
    }

    /** 서버 주소 저장. 빈 값이면 기본값으로 */
    static void setHost(Context context, String newHost) {
        String value = newHost == null || newHost.trim().isEmpty() ? DEFAULT_HOST : newHost.trim();
        host = value;
        prefs(context).edit().putString(KEY_HOST, value).apply();
    }

    /** IPv4 주소(192.168.0.11) 또는 호스트 이름(localhost, my-pc.local)만 허용 */
    static boolean isValidHost(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
            for (String part : t.split("\\.")) {
                if (Integer.parseInt(part) > 255) return false;
            }
            return true;
        }
        return t.matches("[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*")
                && !t.matches("[0-9.]+");
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
