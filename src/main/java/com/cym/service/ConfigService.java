package com.cym.service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;

import org.noear.solon.annotation.Component;
import org.noear.solon.annotation.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.cym.config.HomeConfig;
import com.cym.ext.AsycPack;
import com.cym.model.Group;
import com.cym.model.GroupGroup;
import com.cym.model.GroupUser;
import com.cym.model.Repository;
import com.cym.model.RepositoryGroup;
import com.cym.model.RepositoryUser;
import com.cym.model.Setting;
import com.cym.model.User;
import com.cym.model.WebHook;
import com.cym.sqlhelper.utils.ConditionAndWrapper;
import com.cym.sqlhelper.utils.SqlHelper;
import com.cym.utils.Cmd;
import com.cym.utils.SvnAdminUtils;
import com.cym.utils.SystemTool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.resource.ClassPathResource;
import cn.hutool.core.util.RuntimeUtil;
import cn.hutool.core.util.StrUtil;

@Component
public class ConfigService {
	static final Logger logger = LoggerFactory.getLogger(ConfigService.class);
	@Inject
	SqlHelper sqlHelper;
	@Inject
	RepositoryService repositoryService;
	@Inject
	GroupService groupService;
	@Inject
	HomeConfig homeConfig;
	@Inject
	SettingService settingService;

	@Inject
	SvnAdminUtils svnAdminUtils;
	@Inject
	PermService permService;

	public synchronized void refresh() {
		String passwd = null;
		if (SystemTool.inDocker() && "http".equals(settingService.get("protocol"))) {
			passwd = homeConfig.home + "repo/httpdPasswd";
		} else {
			passwd = homeConfig.home + "repo/passwd";
		}

		String authz = homeConfig.home + "repo/authz";

		// 用户名密码
		List<String> passwdLines = new ArrayList<>();
		passwdLines.add("[users]");
		if (SystemTool.inDocker() && "http".equals(settingService.get("protocol"))) { // 超级用户
			String pass = Cmd.run(10, "htpasswd", "-nb", svnAdminUtils.adminUserName, svnAdminUtils.adminUserPass).out;
			if (!pass.contains("Usage:")) {
				passwdLines.add(pass.trim());
			}
		} else {
			passwdLines.add(svnAdminUtils.adminUserName + " = " + svnAdminUtils.adminUserPass);
		}

		List<User> userList = sqlHelper.findListByQuery(new ConditionAndWrapper().eq(User::getOpen, 0), User.class);
		userList.removeIf(u -> unsafe("账号", u.getName()) || u.getPass() == null || u.getPass().chars().anyMatch(c -> c < 32));
		for (User user : userList) {
			if (SystemTool.inDocker() && "http".equals(settingService.get("protocol"))) {
				String pass = Cmd.run(10, "htpasswd", "-nb", user.getName(), user.getPass()).out.trim();
				passwdLines.add(pass);
			} else {
				passwdLines.add(user.getName() + " = " + user.getPass());
			}
		}
		writeSafe(passwdLines, passwd);

		// 权限
		String want = new ClassPathResource("file/svnserve.conf").readUtf8Str().trim();
		List<Repository> repositories = sqlHelper.findAll(Repository.class);
		repositories.removeIf(r -> unsafe("仓库", r.getName()));
		List<String> authzLines = permService.renderAuthz(repositories, userList, svnAdminUtils.adminUserName);
		for (Repository repository : repositories) {
			// 拷贝配置文件
			String svnserve_conf = homeConfig.home + "/repo/" + repository.getName() + "/conf/svnserve.conf";
			File conf = new File(svnserve_conf);
			// 仓库目录不在了就不要重新建出半个空目录
			if (new File(conf.getParentFile().getParentFile(), "db").isDirectory() && !(conf.exists() && want.equals(FileUtil.readUtf8String(conf)))) {
				FileUtil.mkdir(conf.getParentFile());
				writeSafe(java.util.Collections.singletonList(want), svnserve_conf);
			}
		}

		writeSafe(authzLines, authz);

		// 目录授权
		if (SystemTool.inDocker() && "http".equals(settingService.get("protocol"))) {
			RuntimeUtil.execForStr("chown apache.apache -R " + homeConfig.home + File.separator + "repo" + File.separator);
		}
	}

	/** 旧数据里的名字可能带有会破坏配置文件格式的字符，跳过它，不能连累其他人 */
	private boolean unsafe(String kind, String name) {
		boolean bad = name == null || name.isEmpty() || "@&~$*".indexOf(name.charAt(0)) >= 0 || name.chars().anyMatch(c -> c <= 32 || c == 127 || "=:[]#,/\\\"".indexOf(c) >= 0);
		if (bad) {
			logger.error("{}名“{}”含有不支持的字符，已跳过，请改名", kind, name);
		}
		return bad;
	}

	/** 先写临时文件再替换，svnserve 不会读到写了一半的内容；文件只允许属主读写 */
	private void writeSafe(List<String> lines, String path) {
		Path target = Paths.get(path);
		Path temp = Paths.get(path + ".tmp");
		try {
			Files.deleteIfExists(temp);
			Files.createFile(temp);
			// http 方式由 apache 用户读取，权限交给后面的 chown 处理
			if (!SystemTool.isWindows()) {
				Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"));
			}
			Files.write(temp, (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			throw new IllegalStateException("写入 " + target.getFileName() + " 失败", e);
		}
	}

	public AsycPack getAsycPack() {
		AsycPack asycPack = new AsycPack();
		asycPack.setGroupGroupList(sqlHelper.findAll(GroupGroup.class));
		asycPack.setGroupList(sqlHelper.findAll(Group.class));
		asycPack.setGroupUserList(sqlHelper.findAll(GroupUser.class));
		asycPack.setRepositoryGroupList(sqlHelper.findAll(RepositoryGroup.class));
		asycPack.setRepositoryList(sqlHelper.findAll(Repository.class));
		asycPack.setRepositoryUserList(sqlHelper.findAll(RepositoryUser.class));
		asycPack.setSettingList(sqlHelper.findAll(Setting.class));
		asycPack.setUserList(sqlHelper.findAll(User.class));
		asycPack.setWebHookList(sqlHelper.findAll(WebHook.class));

		return asycPack;
	}

	public void setAsycPack(AsycPack asycPack) {
		sqlHelper.deleteByQuery(new ConditionAndWrapper(), GroupGroup.class);
		sqlHelper.deleteByQuery(new ConditionAndWrapper(), Group.class);
		sqlHelper.deleteByQuery(new ConditionAndWrapper(), GroupUser.class);
		sqlHelper.deleteByQuery(new ConditionAndWrapper(), RepositoryGroup.class);
		sqlHelper.deleteByQuery(new ConditionAndWrapper(), Repository.class);
		sqlHelper.deleteByQuery(new ConditionAndWrapper(), RepositoryUser.class);
		sqlHelper.deleteByQuery(new ConditionAndWrapper(), Setting.class);
		sqlHelper.deleteByQuery(new ConditionAndWrapper(), User.class);
		sqlHelper.deleteByQuery(new ConditionAndWrapper(), WebHook.class);

		sqlHelper.insertAll(asycPack.getGroupGroupList());
		sqlHelper.insertAll(asycPack.getGroupList());
		sqlHelper.insertAll(asycPack.getGroupUserList());
		sqlHelper.insertAll(asycPack.getRepositoryGroupList());
		sqlHelper.insertAll(asycPack.getRepositoryList());
		sqlHelper.insertAll(asycPack.getRepositoryUserList());
		sqlHelper.insertAll(asycPack.getSettingList());
		sqlHelper.insertAll(asycPack.getUserList());
		sqlHelper.insertAll(asycPack.getWebHookList());
	}
	
	public boolean hasSvnserve() {
		boolean hasSvnserve = false;

		if (SystemTool.inDocker()) {
			hasSvnserve = true;
		} else {
			if (SystemTool.isWindows()) {
				hasSvnserve = FileUtil.exist(homeConfig.home + "/subversion/bin/svnserve.exe");
			} else {
				String[] command = { "which svnserve" };
				String rs = RuntimeUtil.execForStr(command);
				hasSvnserve = rs.contains("svnserve");
			}
		}
		return hasSvnserve;
	}

}
