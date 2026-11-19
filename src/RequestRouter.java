import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Set;

/**
 * 요청의 cmd 값에 따라 처리할 코드를 고른다. (소켓 통신 명세서 5장)
 * 1단계 구현 범위: HELLO, PING, LOGIN, LOGOUT
 * 실제 DB 처리는 기존 ShuttleAdminService / ShuttleDAO 를 그대로 사용한다.
 */
public class RequestRouter {

    /** 명세서에는 있지만 아직 구현하지 않은 명령 (2~4단계) */
    private static final Set<String> PLANNED_COMMANDS = Set.of(
            "GET_ROUTES", "GET_SCHEDULE", "GET_SERVICE_DAY",
            "GET_NOTICES", "GET_POSTS", "GET_POST", "CREATE_POST",
            "GET_MY_TRIPS", "REPORT_STATUS", "GET_BUS_STATUS");

    private final ShuttleServer server;
    private final ShuttleAdminService service;

    public RequestRouter(ShuttleServer server, ShuttleAdminService service) {
        this.server = server;
        this.service = service;
    }

    public JsonObject handle(ClientHandler client, String cmd, JsonObject data) throws ApiException {
        if ("HELLO".equals(cmd)) {
            return hello(client, data);
        }
        if (!client.isHelloDone()) {
            throw new ApiException(ApiException.HELLO_REQUIRED, "먼저 HELLO 를 보내야 합니다.");
        }

        try {
            switch (cmd) {
                case "PING":
                    return ping();
                case "LOGIN":
                    return login(client, data);
                case "LOGOUT":
                    return logout(client);
                default:
                    if (PLANNED_COMMANDS.contains(cmd)) {
                        throw new ApiException(ApiException.UNKNOWN_COMMAND, "아직 지원하지 않는 명령입니다 (구현 예정): " + cmd);
                    }
                    throw new ApiException(ApiException.UNKNOWN_COMMAND, "알 수 없는 명령입니다: " + cmd);
            }
        } catch (SQLException e) {
            // SQL 오류 원문은 앱에 보내지 않고 서버 로그에만 남김 (명세서 10장)
            server.log("DB 오류 (" + cmd + "): " + e.getMessage());
            throw new ApiException(ApiException.SERVER_ERROR, "잠시 후 다시 시도해 주세요.");
        }
    }

    // ------------------------------------------------------------------
    // HELLO / PING
    // ------------------------------------------------------------------

    private JsonObject hello(ClientHandler client, JsonObject data) throws ApiException {
        String protocolText = ClientHandler.getString(data, "protocol");
        String clientName = ClientHandler.getString(data, "client");
        if (protocolText == null) throw ApiException.validation("protocol", "protocol 값이 필요합니다.");
        if (clientName == null || clientName.isBlank()) throw ApiException.validation("client", "client 값이 필요합니다.");

        if (ClientHandler.getInt(data, "protocol") != ShuttleServer.PROTOCOL_VERSION) {
            throw new ApiException(ApiException.UNSUPPORTED_PROTOCOL,
                    "앱 버전이 서버와 맞지 않습니다. 앱을 업데이트해 주세요.", null, true);
        }

        try {
            client.markHello();
        } catch (java.io.IOException e) {
            throw new ApiException(ApiException.SERVER_ERROR, "잠시 후 다시 시도해 주세요.");
        }

        JsonObject res = new JsonObject();
        res.addProperty("protocol", ShuttleServer.PROTOCOL_VERSION);
        res.addProperty("serverTime", now());
        res.addProperty("role", client.getRole().name());
        return res;
    }

    private JsonObject ping() {
        JsonObject res = new JsonObject();
        res.addProperty("serverTime", now());
        return res;
    }

    // ------------------------------------------------------------------
    // LOGIN / LOGOUT
    // ------------------------------------------------------------------

    private JsonObject login(ClientHandler client, JsonObject data) throws ApiException, SQLException {
        String driverId = ClientHandler.getString(data, "driverId");
        String password = ClientHandler.getString(data, "password");
        if (driverId == null || driverId.isBlank()) throw ApiException.validation("driverId", "기사 아이디를 입력해 주세요.");
        if (password == null || password.isEmpty()) throw ApiException.validation("password", "비밀번호를 입력해 주세요.");

        ShuttleDTO.DriverBusInfo info = service.loginDriver(driverId.trim(), password);
        if (info == null) {
            // 아이디가 없는지, 비밀번호가 틀렸는지 구분해서 알려줌 (field 로 어느 입력칸인지 표시)
            if (!service.driverIdExists(driverId.trim())) {
                throw new ApiException(ApiException.AUTH_FAILED, "존재하지 않는 아이디입니다.", "driverId", false);
            }
            throw new ApiException(ApiException.AUTH_FAILED, "비밀번호가 올바르지 않습니다.", "password", false);
        }

        // 같은 기사가 다른 기기에서 이미 로그인해 있으면 그 연결은 GUEST 로 되돌리고 FORCE_LOGOUT 전송
        server.claimDriverSession(client, info.driverId);
        client.becomeDriver(info.driverId, info.name);
        server.log(client.describe() + " 로그인 성공: " + info.name);

        JsonObject res = new JsonObject();
        res.addProperty("role", ClientHandler.Role.DRIVER.name());
        res.addProperty("driverId", info.driverId);
        res.addProperty("name", info.name);
        if (info.busId > 0) {
            res.addProperty("busId", info.busId);
            res.addProperty("plateNumber", info.plateNumber);
            res.addProperty("capacity", info.capacity);
        } else {
            res.add("busId", JsonNull.INSTANCE);
            res.add("plateNumber", JsonNull.INSTANCE);
            res.add("capacity", JsonNull.INSTANCE);
        }
        return res;
    }

    private JsonObject logout(ClientHandler client) throws ApiException {
        if (client.getRole() != ClientHandler.Role.DRIVER) {
            throw new ApiException(ApiException.LOGIN_REQUIRED, "로그인한 기사만 로그아웃할 수 있습니다.");
        }
        String name = client.getDriverName();
        client.becomeGuest();
        server.log(client.describe() + " 로그아웃: " + name);

        JsonObject res = new JsonObject();
        res.addProperty("role", ClientHandler.Role.GUEST.name());
        return res;
    }

    static String now() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(new Date());
    }
}
