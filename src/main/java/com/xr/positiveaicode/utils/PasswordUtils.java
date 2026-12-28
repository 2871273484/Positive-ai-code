package com.xr.positiveaicode.utils;

import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.BCrypt;
import org.springframework.util.DigestUtils;

/**
 * 用户密码哈希。
 * 新密码使用 BCrypt（自带随机盐）；历史 MD5+固定盐仍可校验，登录成功后升级。
 */
public final class PasswordUtils {

    private static final String LEGACY_SALT = "positive";

    private PasswordUtils() {
    }

    /**
     * 生成 BCrypt 哈希
     */
    public static String hash(String rawPassword) {
        return BCrypt.hashpw(rawPassword);
    }

    /**
     * 校验明文密码是否匹配库中哈希（BCrypt 或历史 MD5）
     */
    public static boolean matches(String rawPassword, String storedPassword) {
        if (StrUtil.hasBlank(rawPassword, storedPassword)) {
            return false;
        }
        if (isBcryptHash(storedPassword)) {
            return BCrypt.checkpw(rawPassword, storedPassword);
        }
        return legacyMd5(rawPassword).equals(storedPassword);
    }

    /**
     * 历史哈希需要在登录成功后升级为 BCrypt
     */
    public static boolean needsRehash(String storedPassword) {
        return StrUtil.isNotBlank(storedPassword) && !isBcryptHash(storedPassword);
    }

    public static boolean isBcryptHash(String storedPassword) {
        return storedPassword != null
                && (storedPassword.startsWith("$2a$")
                || storedPassword.startsWith("$2b$")
                || storedPassword.startsWith("$2y$"));
    }

    /**
     * 兼容旧版 MD5 加盐哈希，算法须与历史实现保持一致
     */
    static String legacyMd5(String rawPassword) {
        return DigestUtils.md5DigestAsHex((LEGACY_SALT + rawPassword).getBytes());
    }
}
