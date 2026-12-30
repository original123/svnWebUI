package com.cym.utils;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

/** 执行外部命令。参数逐个传递，不经过 shell，避免参数里的特殊字符被当成命令。 */
public class Cmd {
	public final int code;
	public final String out;

	private Cmd(int code, String out) {
		this.code = code;
		this.out = out;
	}

	public boolean ok() {
		return code == 0;
	}

	public static Cmd run(int timeoutSeconds, String... args) {
		Process p = null;
		try {
			ProcessBuilder pb = new ProcessBuilder(args).redirectErrorStream(true);
			pb.environment().put("LC_ALL", SystemTool.isMacOS() ? "en_US.UTF-8" : "C.UTF-8");
			p = pb.start();
			p.getOutputStream().close();
			final Process proc = p;
			final ByteArrayOutputStream buf = new ByteArrayOutputStream();
			Thread t = new Thread(() -> {
				byte[] b = new byte[8192];
				try (InputStream in = proc.getInputStream()) {
					for (int n; (n = in.read(b)) > 0;) {
						synchronized (buf) {
							buf.write(b, 0, n);
						}
					}
				} catch (Exception ignored) {
					// 进程被终止时读取会中断
				}
			});
			t.setDaemon(true);
			t.start();
			if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				return new Cmd(-1, "命令执行超时");
			}
			t.join(1000);
			synchronized (buf) {
				return new Cmd(p.exitValue(), buf.toString("UTF-8"));
			}
		} catch (Exception e) {
			if (p != null) {
				p.destroyForcibly();
			}
			return new Cmd(-1, String.valueOf(e.getMessage()));
		}
	}
}
