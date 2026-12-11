package com.dueflow.auth;

/**
 * 当前登录用户。拦截器解析 token 后写入，业务层从这里取 userId。
 */
public final class UserContext {

    // 线程本地变量，每个线程一个独立的 Map，key 是 ThreadLocal 对象，value 是 userId
    private static final ThreadLocal<Long> USER = new ThreadLocal<>();

    public static void set(Long userId) {
        USER.set(userId);
    }

    public static Long get() {
        return USER.get();
    }

    public static void clear() {
        USER.remove();
    }

    private UserContext() {
    }
}
