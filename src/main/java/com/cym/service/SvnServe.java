package com.cym.service;

import java.io.File;
import java.nio.charset.StandardCharsets;

import org.noear.solon.annotation.Component;
import org.noear.solon.annotation.Inject;

import com.cym.config.HomeConfig;
import com.cym.utils.Cmd;

import cn.hutool.core.io.FileUtil;

/** 管理自己启动的 svnserve。只认自己的 pid 文件，不影响机器上其他 svn 服务。 */
@Component
public class SvnServe {
	@Inject
	HomeConfig homeConfig;

	private File pidFile() {
		return new File(homeConfig.home + "svnserve.pid");
	}

	private String root() {
		return homeConfig.home + "repo";
	}

	/** 返回正在运行的进程号；没有运行返回 null */
	public String runningPid() {
		if (!pidFile().exists()) {
			return null;
		}
		String pid = FileUtil.readUtf8String(pidFile()).trim();
		if (!pid.matches("\\d{1,10}")) {
			return null;
		}
		File proc = new File("/proc/" + pid + "/cmdline");
		String cmd;
		// 进程号可能被系统重新分配，确认命令行确实是自己启动的
		if (new File("/proc/self").exists()) {
			try {
				cmd = proc.exists() ? new String(java.nio.file.Files.readAllBytes(proc.toPath()), StandardCharsets.UTF_8).replace('\0', '\n') : "";
			} catch (Exception e) {
				cmd = "";
			}
			// 参数逐个比对，避免目录名相近时认错
			return cmd.contains("svnserve") && java.util.Arrays.asList(cmd.split("\n")).contains(pidFile().getPath()) ? pid : null;
		} else {
			cmd = Cmd.run(5, "ps", "-o", "command=", "-p", pid).out;
		}
		return cmd.contains("svnserve") && cmd.contains(root()) ? pid : null;
	}

	/** 没能停下来时返回 false */
	public synchronized boolean stop() {
		String pid = runningPid();
		if (pid != null) {
			Cmd.run(5, "kill", pid);
			for (int i = 0; i < 30 && runningPid() != null; i++) {
				sleep(100);
			}
		}
		if (runningPid() != null) {
			return false;
		}
		FileUtil.del(pidFile());
		return true;
	}

	/** 所有仓库共用一份配置，不改动仓库自带的 conf；没登记的仓库在 authz 里没有授权，谁都进不去 */
	public String writeConf() {
		File f = new File(homeConfig.home + "svnserve.conf");
		FileUtil.writeUtf8String("# 由 svnWebUI 生成，每次启动都会覆盖\n[general]\nanon-access = none\nauth-access = write\npassword-db = repo/passwd\nauthz-db = repo/authz\n", f);
		return f.getPath();
	}

	/** 启动失败时返回原因 */
	public synchronized String start(String port) {
		if (runningPid() != null) {
			return null;
		}
		FileUtil.del(pidFile());
		Cmd c = Cmd.run(10, "svnserve", "-d", "-r", root(), "--config-file", writeConf(), "--listen-port", port, "--pid-file", pidFile().getPath());
		for (int i = 0; i < 20 && runningPid() == null; i++) {
			sleep(100);
		}
		if (runningPid() != null) {
			return null;
		}
		return c.ok() ? "端口 " + port + " 可能被占用" : c.out.trim();
	}

	private void sleep(long ms) {
		try {
			Thread.sleep(ms);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
