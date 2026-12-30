package com.cym.api;

import org.noear.solon.annotation.Component;
import org.noear.solon.annotation.Inject;
import org.noear.solon.scheduling.annotation.Scheduled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.cym.service.SettingService;
import com.cym.service.SvnServe;
import com.cym.utils.SystemTool;

/** svnserve 意外退出时自动拉起 */
@Component
public class Watchdog {
	static final Logger logger = LoggerFactory.getLogger(Watchdog.class);
	@Inject
	SvnServe svnServe;
	@Inject
	SettingService settingService;

	@Scheduled(cron = "0/10 * * * * ?")
	public void check() {
		if (SystemTool.isWindows() || !"svn".equals(settingService.get("protocol")) || svnServe.runningPid() != null) {
			return;
		}
		// 和改端口、重启互斥
		synchronized (ApiBase.LOCK) {
			if (svnServe.runningPid() == null) {
				String err = svnServe.start(settingService.get("port"));
				if (err == null) {
					logger.warn("SVN 服务意外退出，已自动重新启动");
				} else {
					logger.error("SVN 服务没有运行，自动启动失败：{}", err);
				}
			}
		}
	}
}
