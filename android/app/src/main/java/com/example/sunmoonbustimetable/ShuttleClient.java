package com.example.sunmoonbustimetable;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 관리자 프로그램(소켓 서버)과의 연결을 담당하는 앱 전체 공용 클라이언트. (소켓 통신 명세서 2~4장)
 *
 *  - 연결·전송은 io 스레드 1개, 수신은 별도 reader 스레드에서 처리 → 메인(UI) 스레드에서 네트워크를 쓰지 않음
 *  - 요청마다 reqId 를 붙이고, 응답의 reqId 로 어느 요청의 답인지 맞춘다. 10초 안에 응답이 없으면 실패
 *  - 처음 요청할 때 자동으로 접속하고 HELLO 를 보낸다
 *  - 10초마다 PING 을 보내 연결을 유지한다 (에뮬레이터 망은 약 20초 무통신이면 끊김)
 *  - 기사가 로그인한 상태에서 연결이 끊기면 1·2·4…최대 30초 간격으로 다시 접속하고 LOGIN 까지 다시 보낸다
 *  - 콜백과 이벤트는 항상 메인 스레드에서 호출된다
 */
public final class ShuttleClient {

    private static final String TAG = "ShuttleClient";

    /** 서버 응답이 아닌, 앱 쪽에서 만든 오류 코드 */
    public static final String ERR_NETWORK = "NETWORK_ERROR";
    public static final String ERR_TIMEOUT = "TIMEOUT";

    /**
     * 앱 안에서만 쓰는 이벤트 (서버가 보내는 이벤트 아님): 연결이 끊겨 못 보낸 기사 보고를
     * 다시 연결된 뒤 자동으로 보냈음. data = REPORT_STATUS 응답
     */
    public static final String EVT_REPORT_RESENT = "LOCAL_REPORT_RESENT";
    /** 못 보낸 보고를 다시 보내 보는 간격 (연결은 살아 있는데 응답만 늦었던 경우) */
    private static final long REPORT_RETRY_MS = 5_000;

    public interface Callback {
        void onSuccess(JSONObject data);

        /** field: 서버가 알려준 문제 입력칸 이름(예: driverId, password). 없으면 null */
        void onError(String code, String message, String field);
    }

    /** 서버가 먼저 보내는 이벤트(FORCE_LOGOUT, SERVER_SHUTDOWN …) */
    public interface EventListener {
        void onEvent(String event, JSONObject data);
    }

    /** 로그인한 기사 정보 (LOGIN 응답) */
    public static final class DriverSession {
        public final String driverId;
        public final String name;
        public final String plateNumber;   // 전담 버스가 없으면 null
        public final Integer capacity;     // 전담 버스가 없으면 null

        DriverSession(JSONObject data) {
            driverId = data.optString("driverId");
            name = data.optString("name");
            plateNumber = data.isNull("plateNumber") ? null : data.optString("plateNumber");
            capacity = data.isNull("capacity") ? null : data.optInt("capacity");
        }
    }

    private static ShuttleClient instance;

    public static synchronized ShuttleClient getInstance() {
        if (instance == null) instance = new ShuttleClient();
        return instance;
    }

    private final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger nextReqId = new AtomicInteger(1);
    private final Map<Integer, Pending> pending = new ConcurrentHashMap<>();
    private final CopyOnWriteArraySet<EventListener> listeners = new CopyOnWriteArraySet<>();

    // 아래 연결 상태는 io 스레드에서만 바꾼다
    private Connection connection;
    private ScheduledFuture<?> pingTask;
    private ScheduledFuture<?> reconnectTask;
    private int reconnectDelaySec = 1;

    // 연결이 끊겨 못 보낸 기사 보고(REPORT_STATUS) 중 가장 최근 것. 다시 접속(재로그인)되면 자동으로 보냄.
    // 보고는 "지금 상태"를 덮어쓰는 것이라 마지막 1건만 보내면 되고, 그 뒤 새 보고를 보냈으면 버림(번호로 비교)
    private volatile JSONObject unsentReport;
    private volatile int unsentReportSeq;
    private final AtomicInteger latestReportSeq = new AtomicInteger();

    // 자동 재로그인용 (로그아웃하거나 강제 로그아웃되면 지움)
    private volatile String savedDriverId;
    private volatile String savedPassword;
    private volatile DriverSession session;

    private ShuttleClient() {
    }

    // ------------------------------------------------------------------
    // 공개 API
    // ------------------------------------------------------------------

    /** 기사 로그인. 성공하면 세션을 저장하고, 이후 연결이 끊겨도 자동으로 다시 로그인한다 */
    public void login(String driverId, String password, Callback callback) {
        JSONObject data = new JSONObject();
        try {
            data.put("driverId", driverId);
            data.put("password", password);
        } catch (JSONException ignored) {
        }
        request("LOGIN", data, new Callback() {
            @Override
            public void onSuccess(JSONObject res) {
                session = new DriverSession(res);
                savedDriverId = driverId;
                savedPassword = password;
                callback.onSuccess(res);
            }

            @Override
            public void onError(String code, String message, String field) {
                callback.onError(code, message, field);
            }
        });
    }

    /** 로그아웃: 서버에 알리고(결과는 기다리지 않음) 저장된 세션·비밀번호를 지운다 */
    public void logout() {
        clearSession();
        io.execute(() -> {
            if (connection != null && connection.helloDone) {
                sendRaw(connection, buildRequest(nextReqId.getAndIncrement(), "LOGOUT", new JSONObject()));
            }
        });
    }

    /**
     * 서버 주소를 바꿨을 때: 지금 연결을 끊고 기사 로그인도 지운다 (다른 서버의 계정일 수 있으므로).
     * 다음 요청부터 새 주소로 접속한다.
     */
    public void changeServer() {
        clearSession();
        BusRepository.clearRouteCache();
        io.execute(() -> {
            if (reconnectTask != null) reconnectTask.cancel(false);
            reconnectTask = null;
            reconnectDelaySec = 1;
            Connection conn = connection;
            connection = null;
            if (pingTask != null) pingTask.cancel(false);
            if (conn != null) conn.close();
            for (Integer id : pending.keySet()) {
                Pending p = pending.remove(id);
                if (p != null && p.async) p.fail(ERR_NETWORK, "서버 주소가 바뀌어 요청을 취소했습니다.");
            }
        });
    }

    public DriverSession getSession() {
        return session;
    }

    /** 요청 1건. 연결이 없으면 접속 + HELLO 를 먼저 한다 */
    public void request(String cmd, JSONObject data, Callback callback) {
        if ("REPORT_STATUS".equals(cmd)) callback = trackReport(data, callback);
        final Callback cb = callback;
        io.execute(() -> {
            try {
                ensureConnected();
            } catch (IOException e) {
                Log.w(TAG, "connect failed: " + ServerConfig.getHost() + ":" + ServerConfig.PORT + " - " + e);
                deliverError(cb, ERR_NETWORK, "서버에 연결할 수 없습니다. (" + ServerConfig.getHost() + ":" + ServerConfig.PORT + ")");
                return;
            } catch (ServerError e) {
                deliverError(cb, e.code, e.getMessage());
                return;
            }
            send(connection, cmd, data, cb);
        });
    }

    // ------------------------------------------------------------------
    // 못 보낸 기사 보고 다시 보내기
    // ------------------------------------------------------------------

    /** 연결 문제로 실패하면 이 보고를 기억해 두고 다시 연결되면 보냄. 성공하거나 서버가 거절하면 잊음 */
    private Callback trackReport(JSONObject data, Callback callback) {
        final int seq = latestReportSeq.incrementAndGet();
        return new Callback() {
            @Override
            public void onSuccess(JSONObject res) {
                if (seq == latestReportSeq.get()) unsentReport = null;
                if (callback != null) callback.onSuccess(res);
            }

            @Override
            public void onError(String code, String message, String field) {
                if (seq == latestReportSeq.get()) {
                    if (ERR_NETWORK.equals(code) || ERR_TIMEOUT.equals(code)) {
                        unsentReport = data;
                        unsentReportSeq = seq;
                        retryUnsentReportLater();
                    } else {
                        unsentReport = null;   // 배정이 바뀌었거나 값이 잘못됨 → 다시 보내도 같은 결과
                    }
                }
                if (callback != null) callback.onError(code, message, field);
            }
        };
    }

    /** 끊겼으면 재접속을 예약하고(재접속 성공 시 보냄), 연결이 살아 있으면 잠시 뒤 다시 보냄 */
    private void retryUnsentReportLater() {
        io.schedule(() -> {
            if (unsentReport == null || savedDriverId == null) return;
            if (connection != null && connection.helloDone) {
                resendUnsentReport();
            } else {
                scheduleReconnect();
            }
        }, REPORT_RETRY_MS, TimeUnit.MILLISECONDS);
    }

    /** io 스레드: 기억해 둔 보고가 아직 가장 최근 것이면 보냄 */
    private void resendUnsentReport() {
        final JSONObject data = unsentReport;
        final int seq = unsentReportSeq;
        if (data == null || session == null || connection == null || !connection.helloDone) return;
        if (seq != latestReportSeq.get()) {   // 그사이 새 보고를 보냄 → 옛 값은 버림
            unsentReport = null;
            return;
        }
        Log.i(TAG, "resend unsent REPORT_STATUS");
        send(connection, "REPORT_STATUS", data, new Callback() {
            @Override
            public void onSuccess(JSONObject res) {
                if (seq == latestReportSeq.get()) {
                    unsentReport = null;
                    for (EventListener l : listeners) l.onEvent(EVT_REPORT_RESENT, res);
                }
            }

            @Override
            public void onError(String code, String message, String field) {
                if (seq != latestReportSeq.get()) return;
                if (ERR_NETWORK.equals(code) || ERR_TIMEOUT.equals(code)) {
                    retryUnsentReportLater();
                } else {
                    unsentReport = null;
                }
            }
        });
    }

    /**
     * 백그라운드 스레드에서 응답을 기다리는 요청 (시간표처럼 BusRefresh 작업 스레드에서 쓰는 경우).
     * 메인 스레드에서 부르면 안 됨: 콜백이 메인 스레드로 오므로 멈춘다.
     */
    public JSONObject requestBlocking(String cmd, JSONObject data) throws IOException {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("requestBlocking 은 메인 스레드에서 쓸 수 없습니다.");
        }
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        final JSONObject[] result = new JSONObject[1];
        final String[] error = new String[1];
        request(cmd, data, new Callback() {
            @Override
            public void onSuccess(JSONObject res) {
                result[0] = res;
                done.countDown();
            }

            @Override
            public void onError(String code, String message, String field) {
                error[0] = message;
                done.countDown();
            }
        });
        try {
            long waitMs = ServerConfig.CONNECT_TIMEOUT_MS + ServerConfig.RESPONSE_TIMEOUT_MS + 2_000L;
            if (!done.await(waitMs, TimeUnit.MILLISECONDS)) throw new IOException("서버 응답이 없습니다.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("요청이 취소되었습니다.");
        }
        if (result[0] == null) throw new IOException(error[0] != null ? error[0] : "서버 요청 실패");
        return result[0];
    }

    public void addEventListener(EventListener listener) {
        listeners.add(listener);
    }

    public void removeEventListener(EventListener listener) {
        listeners.remove(listener);
    }

    // ------------------------------------------------------------------
    // 연결 (io 스레드)
    // ------------------------------------------------------------------

    private void ensureConnected() throws IOException, ServerError {
        if (connection != null && connection.helloDone) return;
        if (connection != null) connection.close();

        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(ServerConfig.getHost(), ServerConfig.PORT), ServerConfig.CONNECT_TIMEOUT_MS);
        socket.setTcpNoDelay(true);
        Connection conn = new Connection(socket);
        connection = conn;
        conn.startReader();

        JSONObject hello = new JSONObject();
        try {
            hello.put("protocol", ServerConfig.PROTOCOL_VERSION);
            hello.put("client", "android");
            hello.put("appVersion", ServerConfig.APP_VERSION);
        } catch (JSONException ignored) {
        }
        sendAndWait(conn, "HELLO", hello);
        conn.helloDone = true;
        Log.i(TAG, "connected + HELLO ok");

        // 기사가 로그인해 있던 상태에서 다시 접속한 경우 LOGIN 도 다시 보냄 (명세서 2장 재연결 규칙)
        String id = savedDriverId;
        String pw = savedPassword;
        if (id != null && pw != null) {
            JSONObject login = new JSONObject();
            try {
                login.put("driverId", id);
                login.put("password", pw);
            } catch (JSONException ignored) {
            }
            try {
                session = new DriverSession(sendAndWait(conn, "LOGIN", login));
                Log.i(TAG, "re-login ok: " + id);
            } catch (ServerError e) {
                // 비밀번호가 바뀌었거나 계정이 삭제된 경우 → 로그인 화면으로 보내도록 알림
                clearSession();
                JSONObject evt = new JSONObject();
                try {
                    evt.put("reason", "다시 로그인해 주세요. (" + e.getMessage() + ")");
                } catch (JSONException ignored) {
                }
                dispatchEvent("FORCE_LOGOUT", evt);
            }
        }

        reconnectDelaySec = 1;
        startPing();
        // 끊긴 동안 못 보낸 기사 보고가 있으면 재로그인 직후 보냄 (지금 처리 중인 요청 다음 순서)
        if (unsentReport != null && session != null) io.execute(this::resendUnsentReport);
    }

    /** io 스레드에서 응답을 기다리는 요청 (HELLO, 재로그인 전용) */
    private JSONObject sendAndWait(Connection conn, String cmd, JSONObject data) throws IOException, ServerError {
        final Object lock = new Object();
        final JSONObject[] result = new JSONObject[1];
        final String[] error = new String[2];
        final boolean[] done = {false};

        Pending p = new Pending(new Callback() {
            @Override
            public void onSuccess(JSONObject res) {
                synchronized (lock) {
                    result[0] = res;
                    done[0] = true;
                    lock.notifyAll();
                }
            }

            @Override
            public void onError(String code, String message, String field) {
                synchronized (lock) {
                    error[0] = code;
                    error[1] = message;
                    done[0] = true;
                    lock.notifyAll();
                }
            }
        }, false);

        int reqId = nextReqId.getAndIncrement();
        pending.put(reqId, p);
        if (!sendRaw(conn, buildRequest(reqId, cmd, data))) {
            pending.remove(reqId);
            throw new IOException("send failed");
        }

        synchronized (lock) {
            long deadline = System.currentTimeMillis() + ServerConfig.RESPONSE_TIMEOUT_MS;
            while (!done[0]) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) break;
                try {
                    lock.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        pending.remove(reqId);
        if (result[0] != null) return result[0];
        if (error[0] == null || ERR_NETWORK.equals(error[0])) throw new IOException(cmd + " no response");
        throw new ServerError(error[0], error[1]);
    }

    /** 비동기 요청: 응답은 reader 스레드가 받아 메인 스레드 콜백으로 전달 */
    private void send(Connection conn, String cmd, JSONObject data, Callback callback) {
        int reqId = nextReqId.getAndIncrement();
        Pending p = new Pending(callback, true);
        pending.put(reqId, p);
        p.timeout = io.schedule(() -> {
            Pending timedOut = pending.remove(reqId);
            if (timedOut != null) timedOut.fail(ERR_TIMEOUT, "서버 응답이 없습니다. 잠시 후 다시 시도해 주세요.");
        }, ServerConfig.RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS);

        if (!sendRaw(conn, buildRequest(reqId, cmd, data))) {
            Pending failed = pending.remove(reqId);
            if (failed != null) failed.fail(ERR_NETWORK, "서버와 연결이 끊어졌습니다.");
        }
    }

    private boolean sendRaw(Connection conn, String line) {
        try {
            conn.write(line);
            return true;
        } catch (IOException e) {
            Log.w(TAG, "send failed: " + e.getMessage());
            conn.close();
            return false;
        }
    }

    private String buildRequest(int reqId, String cmd, JSONObject data) {
        JSONObject msg = new JSONObject();
        try {
            msg.put("type", "REQ");
            msg.put("reqId", reqId);
            msg.put("cmd", cmd);
            msg.put("data", data == null ? new JSONObject() : data);
        } catch (JSONException ignored) {
        }
        return msg.toString();
    }

    private void startPing() {
        if (pingTask != null) pingTask.cancel(false);
        pingTask = io.scheduleWithFixedDelay(() -> {
            Connection conn = connection;
            if (conn != null && conn.helloDone) {
                sendRaw(conn, buildRequest(nextReqId.getAndIncrement(), "PING", new JSONObject()));
            }
        }, ServerConfig.PING_INTERVAL_MS, ServerConfig.PING_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    /** reader 스레드에서 연결이 끊긴 것을 알게 되면 호출 */
    private void onDisconnected(Connection conn) {
        io.execute(() -> {
            if (connection != conn) return;   // 이미 새 연결로 바뀐 경우 무시
            connection = null;
            if (pingTask != null) pingTask.cancel(false);

            // 기다리던 비동기 요청은 모두 실패 처리
            for (Integer id : pending.keySet()) {
                Pending p = pending.get(id);
                if (p != null && p.async && pending.remove(id) != null) {
                    p.fail(ERR_NETWORK, "서버와 연결이 끊어졌습니다.");
                }
            }

            // 기사가 로그인해 있으면 자동 재접속
            if (savedDriverId != null) scheduleReconnect();
        });
    }

    private void scheduleReconnect() {
        if (reconnectTask != null && !reconnectTask.isDone()) return;
        int delay = reconnectDelaySec;
        Log.i(TAG, "reconnect in " + delay + "s");
        reconnectTask = io.schedule(() -> {
            if (savedDriverId == null || (connection != null && connection.helloDone)) return;
            try {
                ensureConnected();
            } catch (IOException | ServerError e) {
                reconnectDelaySec = Math.min(reconnectDelaySec * 2, ServerConfig.RECONNECT_MAX_DELAY_SEC);
                reconnectTask = null;
                scheduleReconnect();
            }
        }, delay, TimeUnit.SECONDS);
    }

    private void clearSession() {
        unsentReport = null;   // 로그아웃·강제 로그아웃: 못 보낸 보고도 버림
        session = null;
        savedDriverId = null;
        savedPassword = null;
    }

    // ------------------------------------------------------------------
    // 수신 (reader 스레드)
    // ------------------------------------------------------------------

    private void onMessage(String line) {
        JSONObject msg;
        try {
            msg = new JSONObject(line);
        } catch (JSONException e) {
            Log.w(TAG, "bad message: " + line);
            return;
        }

        String type = msg.optString("type");
        if ("RES".equals(type)) {
            Pending p = pending.remove(msg.optInt("reqId"));
            if (p == null) return;   // PING·LOGOUT 응답 또는 이미 시간 초과된 요청
            if (msg.optBoolean("ok")) {
                JSONObject data = msg.optJSONObject("data");
                p.succeed(data == null ? new JSONObject() : data);
            } else {
                JSONObject err = msg.optJSONObject("error");
                String code = err == null ? "SERVER_ERROR" : err.optString("code", "SERVER_ERROR");
                String message = err == null ? "알 수 없는 오류" : err.optString("message", "알 수 없는 오류");
                String field = (err == null || err.isNull("field")) ? null : err.optString("field", null);
                p.fail(code, message, field);
            }
        } else if ("EVT".equals(type)) {
            String event = msg.optString("event");
            JSONObject data = msg.optJSONObject("data");
            if ("FORCE_LOGOUT".equals(event)) {
                clearSession();   // 다른 기기에서 로그인 → 자동 재로그인하지 않음
            }
            dispatchEvent(event, data == null ? new JSONObject() : data);
        }
    }

    private void dispatchEvent(String event, JSONObject data) {
        main.post(() -> {
            for (EventListener l : listeners) l.onEvent(event, data);
        });
    }

    private void deliverError(Callback callback, String code, String message) {
        if (callback != null) main.post(() -> callback.onError(code, message, null));
    }

    // ------------------------------------------------------------------
    // 내부 클래스
    // ------------------------------------------------------------------

    private final class Pending {
        final Callback callback;
        final boolean async;          // true: 메인 스레드로 전달, false: io 스레드가 직접 기다림(HELLO 등)
        ScheduledFuture<?> timeout;

        Pending(Callback callback, boolean async) {
            this.callback = callback;
            this.async = async;
        }

        void succeed(JSONObject data) {
            if (timeout != null) timeout.cancel(false);
            if (callback == null) return;
            if (async) main.post(() -> callback.onSuccess(data));
            else callback.onSuccess(data);
        }

        void fail(String code, String message) {
            fail(code, message, null);
        }

        void fail(String code, String message, String field) {
            if (timeout != null) timeout.cancel(false);
            if (callback == null) return;
            if (async) main.post(() -> callback.onError(code, message, field));
            else callback.onError(code, message, field);
        }
    }

    private final class Connection {
        final Socket socket;
        final BufferedReader reader;
        final BufferedWriter writer;
        volatile boolean helloDone = false;
        volatile boolean closed = false;

        Connection(Socket socket) throws IOException {
            this.socket = socket;
            this.reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            this.writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        }

        void startReader() {
            Thread t = new Thread(() -> {
                try {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        onMessage(line);
                    }
                } catch (IOException e) {
                    Log.i(TAG, "reader stopped: " + e.getMessage());
                } finally {
                    close();
                    // HELLO 를 기다리던 io 스레드도 깨워서 실패 처리
                    for (Integer id : pending.keySet()) {
                        Pending p = pending.get(id);
                        if (p != null && !p.async && pending.remove(id) != null) {
                            p.fail(ERR_NETWORK, "connection closed");
                        }
                    }
                    onDisconnected(this);
                }
            }, "shuttle-reader");
            t.setDaemon(true);
            t.start();
        }

        synchronized void write(String line) throws IOException {
            writer.write(line);
            writer.write('\n');
            writer.flush();
        }

        void close() {
            if (closed) return;
            closed = true;
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static final class ServerError extends Exception {
        final String code;

        ServerError(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}
