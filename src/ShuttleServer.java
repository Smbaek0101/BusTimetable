import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 관리자 프로그램 안에서 도는 소켓 서버. (소켓 통신 명세서 2장)
 *  - 포트 5050, 모든 네트워크 주소(0.0.0.0)에서 접속을 받음 → 다른 PC 의 에뮬레이터도 접속 가능
 *  - 접속 대기는 별도 스레드, 접속 1개당 ClientHandler 스레드 1개
 *  - Swing 과 독립적: 화면은 Listener 로 로그·상태만 받아 표시
 */
public class ShuttleServer {

    public static final int PORT = 5050;
    public static final int PROTOCOL_VERSION = 1;

    /** 화면에 로그와 상태를 알려주기 위한 콜백. 서버 스레드에서 호출되므로 Swing 쪽은 invokeLater 로 처리할 것 */
    public interface Listener {
        void onLog(String line);

        void onStateChanged(boolean running, int clientCount);

        /** 기사 운행 보고가 저장됨 (관리자 실시간 운행 현황 갱신용) */
        default void onBusStatus() {
        }

        /** 앱에서 새 게시글(건의·분실물)이 등록됨 (관리자 게시글 관리 자동 새로고침용) */
        default void onPostCreated(String category, String title) {
        }
    }

    /** 기사 앱이 지금 서버에 로그인해 있는지 (관리자 실시간 운행 현황의 "앱 접속") */
    public boolean isDriverOnline(String driverId) {
        if (driverId == null) return false;
        for (ClientHandler c : clients) {
            if (c.getRole() == ClientHandler.Role.DRIVER && driverId.equals(c.getDriverId())) return true;
        }
        return false;
    }

    void fireBusStatus() {
        for (Listener l : listeners) l.onBusStatus();
    }

    void firePostCreated(String category, String title) {
        for (Listener l : listeners) l.onPostCreated(category, title);
    }

    /** 로그인 중인 기사의 운행 시간을 확인하는 주기(초) */
    static final int SHIFT_CHECK_SECONDS = 30;
    /** 예약 공지 발송 시각을 확인하는 주기(초) */
    static final int NOTICE_CHECK_SECONDS = 60;

    private final ShuttleAdminService service;
    private final RequestRouter router;
    private final Set<ClientHandler> clients = ConcurrentHashMap.newKeySet();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private volatile ServerSocket serverSocket;
    private Thread acceptThread;
    private ScheduledExecutorService shiftChecker;

    /** 기사 로그인 시간 제한 (각 운행 앞뒤 30분). 테스트·시연 중에는 관리자 화면에서 끌 수 있음 */
    private volatile boolean shiftLimitEnabled = true;

    public ShuttleServer(ShuttleAdminService service) {
        this.service = service;
        this.router = new RequestRouter(this, service);
    }

    public boolean isShiftLimitEnabled() {
        return shiftLimitEnabled;
    }

    public void setShiftLimitEnabled(boolean enabled) {
        if (shiftLimitEnabled == enabled) return;
        shiftLimitEnabled = enabled;
        log("기사 로그인 시간 제한 " + (enabled ? "켬 (각 운행 앞뒤 " + ShiftPolicy.MARGIN_MINUTES + "분)" : "끔"));
        if (enabled && isRunning()) checkDriverShifts();
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    // ------------------------------------------------------------------
    // 시작 / 중지
    // ------------------------------------------------------------------

    public synchronized void start() throws IOException {
        if (isRunning()) return;
        ServerSocket ss = new ServerSocket(PORT);   // 주소를 지정하지 않으면 모든 네트워크(0.0.0.0)에서 대기
        serverSocket = ss;

        acceptThread = new Thread(() -> acceptLoop(ss), "shuttle-server-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();

        shiftChecker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "shuttle-shift-checker");
            t.setDaemon(true);
            return t;
        });
        shiftChecker.scheduleWithFixedDelay(this::checkDriverShifts,
                SHIFT_CHECK_SECONDS, SHIFT_CHECK_SECONDS, TimeUnit.SECONDS);
        // 예약 공지: 시작하자마자 한 번(서버가 꺼져 있던 동안 시각이 지난 공지) + 1분마다
        shiftChecker.scheduleWithFixedDelay(this::sendDueNotices, 0, NOTICE_CHECK_SECONDS, TimeUnit.SECONDS);

        log("서버 시작: 포트 " + PORT + " / 접속 주소 " + String.join(", ", localIPv4Addresses()));
        fireState();
    }

    /** 서버 중지: 접속 중인 앱에 SERVER_SHUTDOWN 을 보내고 모든 연결을 닫는다 */
    public synchronized void stop() {
        if (!isRunning()) return;
        if (shiftChecker != null) shiftChecker.shutdownNow();
        JsonObject data = new JsonObject();
        data.addProperty("message", "서버가 중지되었습니다.");
        for (ClientHandler c : clients) {
            if (c.isHelloDone()) c.sendEvent("SERVER_SHUTDOWN", data);
            c.close("서버 중지");
        }
        try {
            serverSocket.close();
        } catch (IOException ignored) {
        }
        serverSocket = null;
        log("서버 중지");
        fireState();
    }

    public boolean isRunning() {
        ServerSocket ss = serverSocket;
        return ss != null && !ss.isClosed();
    }

    public int getClientCount() {
        return clients.size();
    }

    private void acceptLoop(ServerSocket ss) {
        while (!ss.isClosed()) {
            try {
                Socket socket = ss.accept();
                socket.setTcpNoDelay(true);
                ClientHandler handler = new ClientHandler(socket, this, router);
                clients.add(handler);
                log(handler.describe() + " 접속 (현재 " + clients.size() + "명)");
                fireState();

                Thread t = new Thread(handler, "shuttle-client-" + handler.describe());
                t.setDaemon(true);
                t.start();
            } catch (SocketException e) {
                break;   // stop() 에서 serverSocket.close() → accept() 가 SocketException 으로 빠져나옴
            } catch (IOException e) {
                log("접속 처리 오류: " + e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------
    // ClientHandler / RequestRouter 에서 호출
    // ------------------------------------------------------------------

    void onClientClosed(ClientHandler handler, String reason) {
        if (clients.remove(handler)) {
            log(handler.describe() + " 연결 종료: " + reason + " (현재 " + clients.size() + "명)");
            fireState();
        }
    }

    /** 같은 기사 ID 로 로그인해 있는 다른 연결을 GUEST 로 되돌리고 FORCE_LOGOUT 을 보낸다 */
    void claimDriverSession(ClientHandler newOwner, String driverId) {
        for (ClientHandler c : clients) {
            if (c != newOwner && c.getRole() == ClientHandler.Role.DRIVER && driverId.equals(c.getDriverId())) {
                JsonObject data = new JsonObject();
                data.addProperty("reason", "다른 기기에서 로그인했습니다.");
                c.sendEvent("FORCE_LOGOUT", data);
                log(c.describe() + " 강제 로그아웃 (다른 기기에서 로그인)");
                c.becomeGuest();
            }
        }
    }

    /** 관리자가 기사 계정을 바꿨을 때(비밀번호 재설정 등): 그 기사로 로그인한 연결을 로그아웃시킴 */
    public void forceLogoutDriver(String driverId, String reason) {
        for (ClientHandler c : clients) {
            if (c.getRole() == ClientHandler.Role.DRIVER && driverId.equals(c.getDriverId())) {
                JsonObject data = new JsonObject();
                data.addProperty("reason", reason);
                c.sendEvent("FORCE_LOGOUT", data);
                log(c.describe() + " 강제 로그아웃 (" + reason + ")");
                c.becomeGuest();
            }
        }
    }

    /** 로그인 중인 기사 중 운행 시간(각 운행 앞뒤 30분)이 지난 기사를 GUEST 로 되돌리고 FORCE_LOGOUT 전송 */
    void checkDriverShifts() {
        if (!shiftLimitEnabled) return;
        LocalDateTime now = LocalDateTime.now();
        for (ClientHandler c : clients) {
            String driverId = c.getDriverId();
            if (c.getRole() != ClientHandler.Role.DRIVER || driverId == null) continue;
            try {
                ShiftPolicy.Result shift = ShiftPolicy.check(service, driverId, now);
                if (shift.allowed) continue;
                JsonObject data = new JsonObject();
                data.addProperty("reason", "배정된 운행 시간(운행 앞뒤 " + ShiftPolicy.MARGIN_MINUTES + "분)이 아니어서 자동으로 로그아웃되었습니다."
                        + (shift.nextFrom != null ? " (다음 로그인 가능: " + shift.nextFrom + ")" : ""));
                c.sendEvent("FORCE_LOGOUT", data);
                log(c.describe() + " 자동 로그아웃 (배정된 운행 시간 아님)");
                c.becomeGuest();
            } catch (Exception e) {
                log("운행 시간 확인 오류 (" + driverId + "): " + e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------
    // 5단계 실시간 알림 (명세서 9장)
    // ------------------------------------------------------------------

    /** 공지 1건을 접속 중인 모든 앱에 NOTICE_PUSH 로 보냄 (관리자 [즉시 공지 등록]) */
    public void pushNotice(int noticeId) {
        if (!isRunning()) return;
        try {
            BoardDAO.NoticeRow n = service.getNotice(noticeId);
            if (n == null) return;
            broadcast("NOTICE_PUSH", RequestRouter.noticeJson(n));
            log("공지 알림 발송: " + n.title + " (" + helloCount() + "명)");
        } catch (Exception e) {
            log("공지 알림 발송 오류: " + e.getMessage());
        }
    }

    /** 이미 보낸 공지를 관리자가 지웠을 때: 앱은 공지 목록을 다시 받고 폰 알림을 지움 */
    public void notifyNoticeDeleted(int noticeId) {
        if (!isRunning()) return;
        JsonObject data = new JsonObject();
        data.addProperty("noticeId", noticeId);
        broadcast("NOTICE_DELETED", data);
        log("공지 삭제 알림 발송: " + noticeId + "번 (" + helloCount() + "명)");
    }

    /** 이미 보낸 공지의 상단 고정이 바뀜: 앱은 공지 목록을 다시 받음 (폰 알림은 다시 띄우지 않음) */
    public void notifyNoticeUpdated(int noticeId, boolean pinned) {
        if (!isRunning()) return;
        JsonObject data = new JsonObject();
        data.addProperty("noticeId", noticeId);
        data.addProperty("pinned", pinned);
        broadcast("NOTICE_UPDATED", data);
        log("공지 " + (pinned ? "상단 고정" : "고정 해제") + " 알림 발송: " + noticeId + "번 (" + helloCount() + "명)");
    }

    /** 예약 시각이 된 공지를 발송 처리하고 NOTICE_PUSH 로 보냄 (1분마다) */
    void sendDueNotices() {
        try {
            for (BoardDAO.NoticeRow n : service.releaseDueNotices()) {
                broadcast("NOTICE_PUSH", RequestRouter.noticeJson(n));
                log("예약 공지 발송: " + n.title + " (" + helloCount() + "명)");
            }
        } catch (Exception e) {
            log("예약 공지 확인 오류: " + e.getMessage());
        }
    }

    /**
     * 관리자가 시간표나 기사 배정을 바꿨음을 알림 → 앱은 시간표·운행 목록을 다시 받는다.
     * routeName 이 null 이면 노선을 특정하지 않음(모든 노선 다시 받기).
     */
    public void notifyScheduleUpdated(String routeName) {
        if (!isRunning()) return;
        JsonObject data = new JsonObject();
        if (routeName != null) data.addProperty("routeName", routeName);
        else data.add("routeName", com.google.gson.JsonNull.INSTANCE);
        broadcast("SCHEDULE_UPDATED", data);
        log("시간표 변경 알림 발송" + (routeName != null ? ": " + routeName : "") + " (" + helloCount() + "명)");
    }

    private int helloCount() {
        int n = 0;
        for (ClientHandler c : clients) if (c.isHelloDone()) n++;
        return n;
    }

    /** HELLO 를 마친 모든 연결에 이벤트 전송 (5단계 실시간 알림에서 사용) */
    public void broadcast(String event, JsonObject data) {
        for (ClientHandler c : clients) {
            if (c.isHelloDone()) c.sendEvent(event, data);
        }
    }

    void log(String message) {
        String line = "[" + new SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(new Date()) + "] " + message;
        for (Listener l : listeners) l.onLog(line);
    }

    private void fireState() {
        boolean running = isRunning();
        int count = clients.size();
        for (Listener l : listeners) l.onStateChanged(running, count);
    }

    // ------------------------------------------------------------------
    // 이 PC 의 IPv4 주소 (시연 때 앱 ServerConfig.HOST 에 넣을 값)
    // ------------------------------------------------------------------

    public static List<String> localIPv4Addresses() {
        List<String> result = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLinkLocalAddress()) {
                        result.add(addr.getHostAddress() + " (" + ni.getDisplayName() + ")");
                    }
                }
            }
        } catch (SocketException ignored) {
        }
        if (result.isEmpty()) result.add("확인 불가");
        return result;
    }
}
