package com.cym.service;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.noear.solon.annotation.Component;
import org.noear.solon.annotation.Inject;
import org.noear.solon.scheduling.annotation.Scheduled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.cym.model.Repository;
import com.cym.sqlhelper.config.DataSourceEmbed;
import com.cym.sqlhelper.utils.SqlHelper;
import com.cym.utils.Cmd;

import cn.hutool.core.io.FileUtil;

/**
 * 自动备份：启动参数 --backup.dir=目录 开启，最好放在另一块盘上。
 * 仓库用 svnadmin hotcopy 增量复制，备份时大家可以照常提交；账号和权限的数据库每天一份，留最近 14 份。
 */
@Component
public class Backup {
	static final Logger logger = LoggerFactory.getLogger(Backup.class);
	static final int KEEP = 14;
	@Inject("${backup.dir:}")
	public String dir;
	@Inject
	SqlHelper sqlHelper;
	@Inject
	SettingService settingService;
	@Inject
	SvnRead svnRead;
	@Inject
	DataSourceEmbed dataSourceEmbed;
	private final AtomicBoolean busy = new AtomicBoolean();

	public boolean enabled() {
		return dir != null && !dir.trim().isEmpty();
	}

	public boolean running() {
		return busy.get();
	}

	@Scheduled(cron = "0 30 2 * * ?")
	public void nightly() {
		run();
	}

	/** 已经在备份时返回 false */
	public boolean runAsync() {
		if (!enabled() || busy.get()) {
			return false;
		}
		Thread t = new Thread(this::run, "backup");
		t.setDaemon(true);
		t.start();
		return true;
	}

	private void run() {
		if (!enabled() || !busy.compareAndSet(false, true)) {
			return;
		}
		List<String> errs = new ArrayList<>();
		try {
			File repos = new File(dir, "repo"), db = new File(dir, "db");
			if (!mkdir(repos) || !mkdir(db)) {
				errs.add("备份目录不能写入：" + dir);
			} else {
				for (Repository r : sqlHelper.findAll(Repository.class)) {
					String e = svnRead.dir(r).isDirectory() ? copy(r, new File(repos, r.getName())) : "仓库文件不见了";
					if (e != null) {
						errs.add(r.getName() + "：" + e);
					}
				}
				copyDb(db);
			}
		} catch (Exception e) {
			logger.error("备份出错", e);
			errs.add(String.valueOf(e.getMessage()));
		} finally {
			try {
				report(String.join("；", errs));
			} catch (Exception e) {
				logger.error("备份结果没有记下来", e);
			} finally {
				busy.set(false);
			}
		}
	}

	private void report(String err) {
		settingService.set("backup.error", err.length() > 500 ? err.substring(0, 500) : err);
		settingService.set("backup.time", String.valueOf(System.currentTimeMillis()));
		if (err.isEmpty()) {
			settingService.set("backup.ok", String.valueOf(System.currentTimeMillis()));
			logger.info("备份完成：{}", dir);
		} else {
			logger.error("备份失败：{}", err);
		}
	}

	private String copy(Repository r, File to) {
		long rev = svnRead.youngest(r);
		Cmd c = Cmd.run(6 * 3600, "svnadmin", "hotcopy", "--incremental", svnRead.dir(r).getPath(), to.getPath());
		if (!c.ok()) {
			return c.out.trim();
		}
		Cmd y = Cmd.run(30, "svnlook", "youngest", to.getPath());
		return y.ok() && Long.parseLong(y.out.trim()) >= rev ? null : "备份里的版本比仓库旧";
	}

	private void copyDb(File db) throws Exception {
		File f = new File(db, "sqlite-" + new SimpleDateFormat("yyyyMMdd").format(new Date()) + ".db"), t = new File(db, f.getName() + ".tmp");
		try (Connection c = dataSourceEmbed.getDataSource().getConnection()) {
			if (!c.getMetaData().getURL().startsWith("jdbc:sqlite:")) {
				return;
			}
			FileUtil.del(t);
			try (Statement s = c.createStatement()) {
				s.executeUpdate("backup to '" + t.getPath().replace("'", "''") + "'");
			}
		}
		// 里面有明文密码（svnserve 的要求），只允许属主读
		if (Files.getFileStore(t.toPath()).supportsFileAttributeView("posix")) {
			Files.setPosixFilePermissions(t.toPath(), PosixFilePermissions.fromString("rw-------"));
		}
		FileUtil.move(t, f, true);
		File[] old = db.listFiles((d, n) -> n.matches("sqlite-\\d{8}\\.db"));
		Arrays.sort(old);
		for (int i = 0; i < old.length - KEEP; i++) {
			FileUtil.del(old[i]);
		}
	}

	private boolean mkdir(File f) throws Exception {
		if (!f.isDirectory() && !f.mkdirs()) {
			return false;
		}
		if (Files.getFileStore(f.toPath()).supportsFileAttributeView("posix")) {
			Files.setPosixFilePermissions(f.toPath(), PosixFilePermissions.fromString("rwx------"));
		}
		return f.canWrite();
	}
}
