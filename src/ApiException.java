/**
 * 소켓 요청 처리 중 클라이언트에게 실패 응답(ok:false)으로 돌려줄 오류.
 * code 값은 소켓 통신 명세서 10장의 오류 코드를 그대로 사용한다.
 */
public class ApiException extends Exception {

    public static final String BAD_REQUEST = "BAD_REQUEST";
    public static final String UNKNOWN_COMMAND = "UNKNOWN_COMMAND";
    public static final String UNSUPPORTED_PROTOCOL = "UNSUPPORTED_PROTOCOL";
    public static final String HELLO_REQUIRED = "HELLO_REQUIRED";
    public static final String AUTH_FAILED = "AUTH_FAILED";
    public static final String LOGIN_REQUIRED = "LOGIN_REQUIRED";
    public static final String FORBIDDEN = "FORBIDDEN";
    public static final String VALIDATION_FAILED = "VALIDATION_FAILED";
    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String SERVER_ERROR = "SERVER_ERROR";

    private final String code;
    private final String field;              // VALIDATION_FAILED 일 때 문제가 된 필드 이름
    private final boolean closeConnection;   // 응답을 보낸 뒤 연결을 끊어야 하는지

    public ApiException(String code, String message) {
        this(code, message, null, false);
    }

    public ApiException(String code, String message, String field, boolean closeConnection) {
        super(message);
        this.code = code;
        this.field = field;
        this.closeConnection = closeConnection;
    }

    public static ApiException validation(String field, String message) {
        return new ApiException(VALIDATION_FAILED, message, field, false);
    }

    public String getCode() {
        return code;
    }

    public String getField() {
        return field;
    }

    public boolean isCloseConnection() {
        return closeConnection;
    }
}
