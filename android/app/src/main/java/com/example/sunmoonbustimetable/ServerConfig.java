package com.example.sunmoonbustimetable;

/**
 * 관리자 프로그램(소켓 서버) 접속 정보. 서버 주소는 이 파일 한 곳에만 적는다. (소켓 통신 명세서 2장)
 */
public final class ServerConfig {

    // 개발(에뮬레이터와 서버가 같은 PC): "10.0.2.2"
    // 시연(서버가 다른 PC): 서버 PC 의 IPv4 주소로 바꾼 뒤 다시 빌드
    //   → 관리자 프로그램 [앱 연동 서버] 화면에 "이 PC 주소"로 표시됨
    public static final String HOST = "10.0.2.2";
    public static final int PORT = 5050;

    public static final int PROTOCOL_VERSION = 1;
    public static final String APP_VERSION = "1.0";
    public static final int CONNECT_TIMEOUT_MS = 5_000;
    public static final int RESPONSE_TIMEOUT_MS = 10_000;
    public static final int PING_INTERVAL_MS = 30_000;
    public static final int RECONNECT_MAX_DELAY_SEC = 30;

    private ServerConfig() {
    }
}
