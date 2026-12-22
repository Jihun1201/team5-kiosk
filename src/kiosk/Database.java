package kiosk;

import java.io.IOException;
import java.nio.file.*;
import java.sql.*;

/**
 * 실행 시 로컬 파일 DB, 테스트 시 별도의 메모리 DB를 사용한다.
 *
 * @param url JDBC 접속 주소
 */
public record Database(String url) {
    /**
     * 각 요청이 독립적으로 닫을 수 있는 JDBC 연결을 연다.
     *
     * @return 새 데이터베이스 연결
     * @throws SQLException 연결하지 못한 경우
     */
    public Connection open() throws SQLException {
        return DriverManager.getConnection(url, "sa", "");
    }

    /**
     * 초기 테이블과 실습용 계정을 한 번만 생성한다.
     *
     * @throws IOException db/schema.sql을 읽지 못한 경우
     * @throws SQLException 테이블이나 계정을 만들지 못한 경우
     */
    public void initialize() throws IOException, SQLException {
        try (var conn = open(); var st = conn.createStatement()) {
            st.execute(Files.readString(Path.of("db/schema.sql")));
            try (var ps = conn.prepareStatement("""
                    INSERT INTO admins(admin_id,password_hash)
                    SELECT 'owner', ? WHERE NOT EXISTS
                    (SELECT 1 FROM admins WHERE admin_id='owner')""")) {
                ps.setString(1, AdminAuthController.hash("Cafe5!2026"));
                ps.executeUpdate();
            }
        }
    }
}
