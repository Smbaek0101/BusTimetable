import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

public class DBConnectionManager {
    private static final String DEFAULT_URL = "jdbc:mysql://localhost:3306/shuttle_db?serverTimezone=Asia/Seoul&characterEncoding=UTF-8";

    // 로컬 환경마다 DB 계정이 달라 코드 수정이 번거롭지 않도록 설정 파일로 분리함.
    // 사용법: shuttle_db_init.sql 옆의 db.local.properties1을 복사해 파일명 끝의 '1'을 제거한 뒤,
    // db.user와 db.password에 본인 MySQL 계정을 입력하고 프로젝트 루트에서 실행.
    // (db.local.properties는 .gitignore에 등록되어 Git에 올라가지 않음)
    
    private static final Path CONFIG_PATH = Path.of("db.local.properties");

    static {
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new RuntimeException("MySQL JDBC 드라이버를 찾을 수 없습니다.", e);
        }
    }

    public static Connection getConnection() throws SQLException {
        Properties config = new Properties();
        try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
            config.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            throw new SQLException("DB 설정 파일을 읽을 수 없습니다: " + CONFIG_PATH.toAbsolutePath(), e);
        }

        String user = config.getProperty("db.user", "").trim();
        String password = config.getProperty("db.password");
        if (user.isEmpty() || password == null) {
            throw new SQLException(CONFIG_PATH.toAbsolutePath() + "에 db.user와 db.password를 설정하세요.");
        }

        String url = config.getProperty("db.url", DEFAULT_URL);
        return DriverManager.getConnection(url, user, password);
    }
}
