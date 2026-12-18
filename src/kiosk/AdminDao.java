package kiosk;

import java.sql.*;
import java.util.Optional;

/** 관리자 정보 조회를 담당한다. */
public record AdminDao(Database db) {
    /** ID가 일치하는 한 계정을 조회한다. */
    public Optional<AdminDto> findById(String id) throws SQLException {
        try (var conn = db.open();
             var ps = conn.prepareStatement("SELECT password_hash FROM admins WHERE admin_id=?")) {
            ps.setString(1, id);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new AdminDto(id, rs.getString(1))) : Optional.empty();
            }
        }
    }
}
