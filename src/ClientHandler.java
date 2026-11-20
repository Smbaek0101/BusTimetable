import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * 앱 1개와의 소켓 연결을 담당한다. 연결 1개당 스레드 1개에서 run() 이 돈다.
 *
 * 통신 규칙(명세서 2·3장):
 *  - UTF-8, JSON 객체 1개 = 한 줄('\n' 으로 끝남)
 *  - 접속 후 10초 안에 HELLO 가 없으면 연결 종료
 *  - HELLO 이후 90초 동안 아무 메시지가 없으면 연결 종료 (앱은 30초마다 PING)
 *  - 한 줄이 64KB 를 넘으면 BAD_REQUEST 후 연결 종료
 */
public class ClientHandler implements Runnable {

    static final int HELLO_TIMEOUT_MS = 10_000;
    static final int IDLE_TIMEOUT_MS = 90_000;
    static final int MAX_LINE_CHARS = 64 * 1024;

    public enum Role { NONE, GUEST, DRIVER }

    private final Socket socket;
    private final ShuttleServer server;
    private final RequestRouter router;
    private final String remote;
    private final BufferedReader reader;
    private final BufferedWriter writer;

    private volatile boolean closed = false;
    private volatile Role role = Role.NONE;
    private volatile String driverId;
    private volatile String driverName;

    public ClientHandler(Socket socket, ShuttleServer server, RequestRouter router) throws IOException {
        this.socket = socket;
        this.server = server;
        this.router = router;
        this.remote = socket.getInetAddress().getHostAddress() + ":" + socket.getPort();
        this.reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        this.writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
    }

    @Override
    public void run() {
        String closeReason = "연결 종료";
        try {
            socket.setSoTimeout(HELLO_TIMEOUT_MS);
            while (!closed) {
                String line;
                try {
                    line = readLimitedLine();
                } catch (LineTooLongException e) {
                    sendError(0, null, new ApiException(ApiException.BAD_REQUEST,
                            "메시지 한 줄이 64KB 를 넘었습니다.", null, true));
                    closeReason = "64KB 초과 메시지";
                    break;
                }
                if (line == null) {
                    closeReason = "앱이 연결을 끊음";
                    break;
                }
                if (line.isBlank()) continue;
                if (!handleLine(line)) {
                    closeReason = "서버가 연결을 끊음";
                    break;
                }
            }
        } catch (SocketTimeoutException e) {
            closeReason = (role == Role.NONE) ? "10초 안에 HELLO 없음" : "90초 동안 메시지 없음";
        } catch (IOException e) {
            if (!closed) closeReason = "통신 오류: " + e.getMessage();
        } finally {
            close(closeReason);
        }
    }

    /** 한 줄을 처리한다. 연결을 계속 유지하면 true */
    private boolean handleLine(String line) {
        JsonObject msg;
        try {
            JsonElement el = JsonParser.parseString(line);
            if (!el.isJsonObject()) throw new JsonParseException("not an object");
            msg = el.getAsJsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            sendError(0, null, new ApiException(ApiException.BAD_REQUEST, "JSON 형식이 올바르지 않습니다."));
            return true;
        }

        int reqId = getInt(msg, "reqId");
        String cmd = getString(msg, "cmd");
        if (!"REQ".equals(getString(msg, "type")) || cmd == null || cmd.isBlank()) {
            sendError(reqId, cmd, new ApiException(ApiException.BAD_REQUEST, "type 이 REQ 이고 cmd 가 있어야 합니다."));
            return true;
        }
        JsonObject data = (msg.has("data") && msg.get("data").isJsonObject())
                ? msg.getAsJsonObject("data") : new JsonObject();

        if (!"PING".equals(cmd)) {
            server.log(describe() + " → " + cmd);
        }

        try {
            JsonObject result = router.handle(this, cmd, data);
            sendOk(reqId, cmd, result);
            return true;
        } catch (ApiException e) {
            server.log(describe() + " 실패 " + cmd + " : " + e.getCode() + " (" + e.getMessage() + ")");
            sendError(reqId, cmd, e);
            return !e.isCloseConnection();
        }
    }

    // ------------------------------------------------------------------
    // 세션 상태 (RequestRouter 가 바꾼다)
    // ------------------------------------------------------------------

    public Role getRole() {
        return role;
    }

    public boolean isHelloDone() {
        return role != Role.NONE;
    }

    /** HELLO 성공: GUEST 가 되고, 유휴 시간 제한을 90초로 늘린다 */
    void markHello() throws IOException {
        if (role == Role.NONE) role = Role.GUEST;
        socket.setSoTimeout(IDLE_TIMEOUT_MS);
    }

    void becomeDriver(String driverId, String driverName) {
        this.driverId = driverId;
        this.driverName = driverName;
        this.role = Role.DRIVER;
    }

    void becomeGuest() {
        this.driverId = null;
        this.driverName = null;
        if (role != Role.NONE) role = Role.GUEST;
    }

    public String getDriverId() {
        return driverId;
    }

    public String getDriverName() {
        return driverName;
    }

    /** 로그에 쓰는 이름: "192.168.0.5:51234" 또는 "192.168.0.5:51234(drv01)" */
    public String describe() {
        String id = driverId;
        return id == null ? remote : remote + "(" + id + ")";
    }

    // ------------------------------------------------------------------
    // 보내기 (서버의 다른 스레드에서 이벤트를 보낼 수도 있으므로 synchronized)
    // ------------------------------------------------------------------

    void sendOk(int reqId, String cmd, JsonObject data) {
        JsonObject res = new JsonObject();
        res.addProperty("type", "RES");
        res.addProperty("reqId", reqId);
        res.addProperty("cmd", cmd);
        res.addProperty("ok", true);
        res.add("data", data == null ? new JsonObject() : data);
        send(res);
    }

    void sendError(int reqId, String cmd, ApiException e) {
        JsonObject err = new JsonObject();
        err.addProperty("code", e.getCode());
        err.addProperty("message", e.getMessage());
        if (e.getField() != null) err.addProperty("field", e.getField());

        JsonObject res = new JsonObject();
        res.addProperty("type", "RES");
        res.addProperty("reqId", reqId);
        res.addProperty("cmd", cmd);
        res.addProperty("ok", false);
        res.add("error", err);
        send(res);
    }

    public void sendEvent(String event, JsonObject data) {
        JsonObject evt = new JsonObject();
        evt.addProperty("type", "EVT");
        evt.addProperty("event", event);
        evt.add("data", data == null ? new JsonObject() : data);
        send(evt);
    }

    private synchronized void send(JsonObject msg) {
        if (closed) return;
        try {
            writer.write(msg.toString());   // Gson 은 문자열 안의 줄바꿈을 \n 으로 이스케이프하므로 항상 한 줄
            writer.write('\n');
            writer.flush();
        } catch (IOException e) {
            close("보내기 실패: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 종료
    // ------------------------------------------------------------------

    public void close(String reason) {
        if (closed) return;
        closed = true;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
        server.onClientClosed(this, reason);
    }

    // ------------------------------------------------------------------
    // 내부 유틸
    // ------------------------------------------------------------------

    /** '\n' 까지 읽는다. 연결이 끊기면 null, 64KB 를 넘으면 LineTooLongException */
    private String readLimitedLine() throws IOException {
        StringBuilder sb = new StringBuilder();
        int ch;
        while ((ch = reader.read()) != -1) {
            if (ch == '\n') {
                int len = sb.length();
                if (len > 0 && sb.charAt(len - 1) == '\r') sb.setLength(len - 1);
                return sb.toString();
            }
            if (sb.length() >= MAX_LINE_CHARS) throw new LineTooLongException();
            sb.append((char) ch);
        }
        return null;
    }

    private static class LineTooLongException extends IOException {
    }

    static String getString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return null;
        JsonElement el = obj.get(key);
        return el.isJsonPrimitive() ? el.getAsString() : null;
    }

    static int getInt(JsonObject obj, String key) {
        try {
            String s = getString(obj, key);
            return s == null ? 0 : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
