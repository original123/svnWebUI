package com.cym.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.noear.solon.annotation.Component;
import org.noear.solon.annotation.Inject;
import org.noear.solon.core.handle.Context;

import com.cym.model.User;
import com.cym.sqlhelper.utils.SqlHelper;

/** 页面登录状态、登录限速、随机密码 */
@Component
public class Auth {
	static final String COOKIE = "SVNWEBUI";
	static final long TTL = 8 * 3600_000L;
	static final int MAX_FAIL = 8;
	static final long FAIL_WINDOW = 10 * 60_000L;
	private static final SecureRandom RND = new SecureRandom();
	private static final String CHARS = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789";

	private static class Session {
		String userId;
		long expire;
	}

	private final Map<String, Session> sessions = new ConcurrentHashMap<>();
	private final Map<String, Deque<Long>> fails = new ConcurrentHashMap<>();
	@Inject
	SqlHelper sqlHelper;
	/** 前面有自己的反向代理时，填代理写入真实来源 IP 的请求头，如 X-Real-IP。不填就不信任任何请求头，防止伪造 */
	@Inject("${proxy.ipHeader:}")
	String ipHeader;

	public String clientIp(Context ctx) {
		String h = ipHeader == null || ipHeader.isEmpty() ? null : ctx.header(ipHeader);
		return h == null || h.trim().isEmpty() ? ctx.remoteIp() : h.trim();
	}

	public static String randomToken() {
		byte[] b = new byte[32];
		RND.nextBytes(b);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
	}

	/** 12 位随机密码，去掉了容易看混的字符 */
	public static String randomPassword() {
		while (true) {
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < 12; i++) {
				sb.append(CHARS.charAt(RND.nextInt(CHARS.length())));
			}
			String p = sb.toString();
			if (p.matches(".*[a-z].*") && p.matches(".*[A-Z].*") && p.matches(".*\\d.*")) {
				return p;
			}
		}
	}

	public static boolean weak(String name, String pass) {
		return pass == null || pass.length() < 10 || pass.toLowerCase().contains(name.toLowerCase());
	}

	public static boolean same(String a, String b) {
		return MessageDigest.isEqual(String.valueOf(a).getBytes(StandardCharsets.UTF_8), String.valueOf(b).getBytes(StandardCharsets.UTF_8));
	}

	public void checkLimit(String key) {
		checkLimit(key, MAX_FAIL);
	}

	public void clear(String key) {
		fails.remove(key);
	}

	public void checkLimit(String key, int max) {
		Deque<Long> q = fails.get(key);
		if (q != null) {
			synchronized (q) {
				while (!q.isEmpty() && q.peekFirst() < System.currentTimeMillis() - FAIL_WINDOW) {
					q.pollFirst();
				}
				if (q.size() >= max) {
					throw new ApiException(429, "输错次数太多，请 10 分钟后再试");
				}
			}
		}
	}

	public void fail(String key) {
		if (fails.size() > 10000) {
			// 只清掉过期的，不能让人靠刷大量账号把自己的失败记录冲掉
			long old = System.currentTimeMillis() - FAIL_WINDOW;
			fails.values().removeIf(x -> {
				synchronized (x) {
					return x.isEmpty() || x.peekLast() < old;
				}
			});
		}
		Deque<Long> q = fails.computeIfAbsent(key, k -> new ArrayDeque<>());
		synchronized (q) {
			q.addLast(System.currentTimeMillis());
		}
	}

	public void login(Context ctx, User user) {
		long now = System.currentTimeMillis();
		sessions.values().removeIf(s -> s.expire < now);
		Session s = new Session();
		s.userId = user.getId();
		s.expire = now + TTL;
		String token = randomToken();
		sessions.put(token, s);
		boolean https = "https".equalsIgnoreCase(ctx.header("X-Forwarded-Proto")) || ctx.isSecure();
		ctx.headerSet("Set-Cookie", COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + TTL / 1000 + (https ? "; Secure" : ""));
	}

	public void logout(Context ctx) {
		String t = ctx.cookie(COOKIE);
		if (t != null) {
			sessions.remove(t);
		}
		ctx.headerSet("Set-Cookie", COOKIE + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
	}

	/** 改密码、停用后，让这个人其他的登录全部失效 */
	public void kick(String userId, String exceptToken) {
		sessions.entrySet().removeIf(e -> e.getValue().userId.equals(userId) && !e.getKey().equals(exceptToken));
	}

	/** 每次请求都重新查用户，停用后立即生效 */
	public User current(Context ctx) {
		String t = ctx.cookie(COOKIE);
		Session s = t == null ? null : sessions.get(t);
		if (s == null || s.expire < System.currentTimeMillis()) {
			return null;
		}
		User u = sqlHelper.findById(s.userId, User.class);
		return u == null || u.getOpen() == null || u.getOpen() != 0 ? null : u;
	}
}
