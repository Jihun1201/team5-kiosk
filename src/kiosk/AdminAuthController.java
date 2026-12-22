package kiosk;

import java.security.*;
import java.sql.SQLException;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * 입력을 검사하고 저장된 해시와 입력값을 비교한다. 요구사항 SYS02-001에 해당한다.
 *
 * @param dao 관리자 계정 조회 객체
 */
public record AdminAuthController(AdminDao dao) {
    /**
     * 비밀번호의 공백은 보존한다. 인증 실패 원인은 외부에 구분해서 알리지 않는다.
     *
     * @param id 관리자 아이디
     * @param pw 입력한 비밀번호
     * @return 계정이 있고 비밀번호가 맞으면 true
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     */
    public boolean login(String id, String pw) throws SQLException {
        if (id == null || pw == null || id.isBlank() || pw.isBlank()
                || id.length() > 40 || pw.length() > 128) return false;
        var user = dao.findById(id);
        return user.isPresent() && verifyPassword(pw, user.get().passwordHash());
    }

    /**
     * 비밀번호와 salt로 256비트 비교값을 만든다. PBKDF2를 60만 번 반복하고 계산용으로 복사한 비밀번호는 끝나면 지운다.
     *
     * @param pw 비밀번호 원문
     * @param salt 계정마다 다른 임의의 값
     * @return 유도한 키
     */
    private static byte[] derive(String pw, byte[] salt) {
        var spec = new PBEKeySpec(pw.toCharArray(), salt, 600_000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        } finally { spec.clearPassword(); }
    }

    /**
     * 새 salt를 만들어 저장용 비밀번호 해시를 만든다.
     *
     * @param pw 비밀번호 원문
     * @return Base64로 표현한 salt와 해시를 콜론으로 이은 문자열
     */
    static String hash(String pw) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        var encoder = Base64.getEncoder();
        return encoder.encodeToString(salt) + ":" + encoder.encodeToString(derive(pw, salt));
    }

    /**
     * 저장된 salt로 동일한 키를 유도하고 바이트 배열을 비교한다.
     *
     * @param pw 입력한 비밀번호
     * @param stored 저장된 salt와 해시 문자열
     * @return 두 값이 같으면 true
     */
    public boolean verifyPassword(String pw, String stored) {
        String[] pair = stored.split(":");
        var decoder = Base64.getDecoder();
        return MessageDigest.isEqual(derive(pw, decoder.decode(pair[0])), decoder.decode(pair[1]));
    }
}
