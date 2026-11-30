package cn.zhenyuan.carmember;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * 密码摘要与一次性请求证明工具。
 *
 * <p>持久化密码使用带随机盐的 PBKDF2-HMAC-SHA256；比较使用恒定时间函数。
 * 此类不记录也不返回明文密码。</p>
 */
final class PasswordDigests {

    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordDigests() {
    }

    /** @return 可持久化的“盐.摘要”格式字符串 */
    static String encode(String password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);

        return HexFormat.of().formatHex(salt)
            + "."
            + HexFormat.of().formatHex(digest(password, salt));
    }

    /**
     * 基于请求编号生成确定性的密码证明，用于避免在重复请求记录中保存明文。
     */
    static String requestProof(String password, String requestKey) {
        byte[] salt=HexFormat.of().parseHex(Accounts.hash(requestKey).substring(0,32));
        return HexFormat.of().formatHex(digest(password,salt));
    }

    /** 校验明文密码与持久化摘要，畸形摘要统一视为不匹配。 */
    static boolean matches(String password, String stored) {
        if (password == null || stored == null) {
            return false;
        }

        String[] parts = stored.split("\\.", -1);
        if (parts.length != 2) {
            return false;
        }

        try {
            byte[] salt = HexFormat.of().parseHex(parts[0]);
            byte[] expected = HexFormat.of().parseHex(parts[1]);

            if (salt.length != 16 || expected.length != 32) {
                return false;
            }

            byte[] actual = digest(password, salt);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** 使用 210000 次 PBKDF2 迭代生成 256 位摘要。 */
    private static byte[] digest(String password, byte[] salt) {
        PBEKeySpec key = new PBEKeySpec(
            password.toCharArray(),
            salt,
            210000,
            256
        );

        try {
            return SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(key)
                .getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("密码摘要计算失败", e);
        } finally {
            key.clearPassword();
        }
    }
}
