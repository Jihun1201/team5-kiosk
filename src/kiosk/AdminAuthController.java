package kiosk;

import java.security.*;
import java.sql.SQLException;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** SYS02-001. 입력을 검사하고 저장된 해시와 입력값을 비교한다. */
public record AdminAuthController(AdminDao dao) {
    /** 비밀번호의 공백은 보존한다. 인증 실패 원인은 외부에 구분해서 알리지 않는다. */
    public boolean login(String id, String pw) throws SQLException {
        if (id == null || pw == null || id.isBlank() || pw.isBlank()
                || id.length() > 40 || pw.length() > 128) return false;
        var user = dao.findById(id);
        return user.isPresent() && verifyPassword(pw, user.get().passwordHash());
    }

    private static byte[] derive(String pw, byte[] salt) {
        var spec = new PBEKeySpec(pw.toCharArray(), salt, 600_000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        } finally { spec.clearPassword(); }
    }

    static String hash(String pw) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        var encoder = Base64.getEncoder();
        return encoder.encodeToString(salt) + ":" + encoder.encodeToString(derive(pw, salt));
    }

    /** 저장된 salt로 동일한 키를 유도하고 바이트 배열을 비교한다. */
    public boolean verifyPassword(String pw, String stored) {
        String[] pair = stored.split(":");
        var decoder = Base64.getDecoder();
        return MessageDigest.isEqual(derive(pw, decoder.decode(pair[0])), decoder.decode(pair[1]));
    }
}
