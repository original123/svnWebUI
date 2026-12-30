package com.cym.api;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.noear.solon.annotation.Controller;
import org.noear.solon.annotation.Get;
import org.noear.solon.annotation.Init;
import org.noear.solon.annotation.Inject;
import org.noear.solon.annotation.Mapping;
import org.noear.solon.annotation.Post;
import org.noear.solon.core.handle.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.cym.config.HomeConfig;
import com.cym.config.VersionConfig;
import com.cym.model.ProjectOwner;
import com.cym.model.Repository;
import com.cym.model.User;
import com.cym.service.PermService;
import com.cym.service.SvnRead;
import com.cym.service.UserService;
import com.cym.utils.PathUtls;

import cn.hutool.core.io.FileUtil;
import cn.hutool.json.JSONObject;

/** 初始化、登录、个人信息 */
@Controller
@Mapping("/api")
public class SessionApi extends ApiBase {
	static final Logger logger = LoggerFactory.getLogger(SessionApi.class);
	@Inject
	Auth auth;
	@Inject
	UserService userService;
	@Inject
	PathUtls pathUtls;
	@Inject
	HomeConfig homeConfig;
	@Inject
	VersionConfig versionConfig;
	@Inject
	SvnRead svnRead;

	private File setupFile() {
		return new File(homeConfig.home + "setup-token.txt");
	}

	private boolean needSetup() {
		return sqlHelper.findAllCount(User.class) == 0;
	}

	/** 首次使用要输入服务器上的初始化口令，防止刚部署好就被别人抢先注册管理员 */
	private String setupToken() {
		if (!setupFile().exists()) {
			FileUtil.writeString(Auth.randomPassword(), setupFile(), StandardCharsets.UTF_8);
			setupFile().setReadable(false, false);
			setupFile().setReadable(true, true);
			logger.info("首次使用：初始化口令已写入 {}", setupFile().getPath());
		}
		return FileUtil.readString(setupFile(), StandardCharsets.UTF_8).trim();
	}

	@Get
	@Mapping("/boot")
	public Map<String, Object> boot(Context ctx) {
		boolean setup = needSetup();
		if (setup) {
			setupToken();
		}
		User u = me(ctx);
		return map("setup", setup, "setupFile", setup ? setupFile().getPath() : "", "version", versionConfig.currentVersion, "user",
				u == null ? null : map("id", u.getId(), "name", u.getName(), "trueName", show(u), "admin", admin(u), "weak", Auth.weak(u.getName(), u.getPass())));
	}

	@Post
	@Mapping("/setup")
	public Map<String, Object> setup(Context ctx) {
		JSONObject b = body(ctx);
		return tx(() -> {
			if (!needSetup()) {
				throw new ApiException("已经初始化过了，请直接登录");
			}
			String key = "setup|" + auth.clientIp(ctx);
			auth.checkLimit(key);
			if (!Auth.same(setupToken(), str(b, "token", 64))) {
				auth.fail(key);
				throw new ApiException("初始化口令不对");
			}
			User u = new User();
			u.setName(UserApi.checkName(str(b, "name", 32)));
			u.setTrueName(str(b, "trueName", 30));
			u.setPass(checkPass(u.getName(), b.getStr("pass")));
			u.setType(1);
			sqlHelper.insert(u);
			configService.refresh();
			FileUtil.del(setupFile());
			auth.login(ctx, u);
			return map("ok", true);
		});
	}

	static String checkPass(String name, String pass) {
		if (pass == null || pass.length() > 64 || !pass.matches("[\\x21-\\x7e]+")) {
			throw new ApiException("密码只能用英文字母、数字和符号，不能有空格，最长 64 位");
		}
		if (Auth.weak(name, pass)) {
			throw new ApiException("密码至少 10 位，并且不能包含账号名");
		}
		return pass;
	}

	@Post
	@Mapping("/login")
	public Map<String, Object> login(Context ctx) {
		JSONObject b = body(ctx);
		String name = str(b, "name", 64);
		// 同一来源试同一账号 8 次就锁；同一来源试很多账号、很多来源试同一账号，用宽一些的上限，免得办公室共用出口的人互相影响
		String ip = auth.clientIp(ctx);
		String k0 = "login|" + ip + "|" + name, k1 = "ip|" + ip, k2 = "name|" + name;
		auth.checkLimit(k0);
		auth.checkLimit(k1, 40);
		auth.checkLimit(k2, 100);
		User u = userService.getByName(name, null);
		boolean ok = Auth.same(u == null ? "" : u.getPass(), b.getStr("pass", "")) && u != null && active(u) && canLogin(u);
		if (!ok) {
			auth.fail(k0);
			auth.fail(k1);
			auth.fail(k2);
			throw new ApiException("账号或密码不对");
		}
		auth.clear(k0);
		auth.login(ctx, u);
		return map("ok", true);
	}

	@Post
	@Mapping("/logout")
	public Map<String, Object> logout(Context ctx) {
		auth.logout(ctx);
		return map("ok", true);
	}

	/** 我能访问的仓库和目录，以及登记在我名下的项目 */
	@Get
	@Mapping("/me")
	public Map<String, Object> mine(Context ctx) {
		User u = me(ctx);
		String base = pathUtls.buildUrl(settingService.get("port"));
		List<Object> repos = new ArrayList<>(), projects = new ArrayList<>();
		List<ProjectOwner> owners = sqlHelper.findAll(ProjectOwner.class);
		owners.sort((a, b) -> a.getPath().compareTo(b.getPath()));
		for (Repository r : sqlHelper.findAll(Repository.class)) {
			if (!svnRead.dir(r).isDirectory()) {
				continue;
			}
			PermService.Snapshot s = permService.snapshot(r);
			Map<String, List<String>> seen = new HashMap<>();
			String root = s.effective(u.getId(), "/");
			List<Object> dirs = new ArrayList<>();
			boolean any = !"no".equals(root);
			for (String p : s.paths()) {
				String l = s.effective(u.getId(), p);
				String up = "/".equals(p) ? "/" : s.effective(u.getId(), p.lastIndexOf('/') <= 0 ? "/" : p.substring(0, p.lastIndexOf('/')));
				if (!"/".equals(p) && !"no".equals(l) && !l.equals(up) && exists(r, p, seen)) {
					dirs.add(map("path", p, "level", l));
					any = true;
				}
			}
			for (ProjectOwner p : owners) {
				boolean own = u.getId().equals(p.getOwnerId());
				String l = s.effective(u.getId(), p.getPath());
				if (r.getId().equals(p.getRepositoryId()) && !"no".equals(l)
						&& (own || p.getMemberIds() != null && Arrays.asList(p.getMemberIds().split(",")).contains(u.getId())) && exists(r, p.getPath(), seen)) {
					projects.add(map("name", r.getName() + p.getPath(), "url", base + "/" + r.getName() + SvnRead.encode(p.getPath()), "owner", own, "level", l));
				}
			}
			if (any) {
				repos.add(map("id", r.getId(), "name", r.getName(), "mark", r.getMark(), "url", base + "/" + r.getName(), "level", root, "readOnly", Boolean.TRUE.equals(r.getReadOnly()), "dirs", dirs));
			}
		}
		return map("repos", repos, "projects", projects);
	}

	/** 目录可能已改名或删除，不存在的不给地址 */
	private boolean exists(Repository r, String path, Map<String, List<String>> seen) {
		try {
			return svnRead.exists(r, path, seen, true);
		} catch (ApiException e) {
			return false;
		}
	}

	@Post
	@Mapping("/me/password")
	public Map<String, Object> password(Context ctx) {
		JSONObject b = body(ctx);
		return tx(() -> {
			// 重新查一次，避免把刚被停用或降级的状态写回去
			User u = user(me(ctx).getId());
			if (!active(u)) {
				throw new ApiException(401, "账号已停用");
			}
			String key = "pass|" + u.getId();
			auth.checkLimit(key);
			if (!Auth.same(u.getPass(), b.getStr("old", ""))) {
				auth.fail(key);
				throw new ApiException("原密码不对");
			}
			u.setPass(checkPass(u.getName(), b.getStr("pass")));
			sqlHelper.updateById(u);
			configService.refresh();
			auth.kick(u.getId(), ctx.cookie(Auth.COOKIE));
			log(ctx, "修改了自己的密码");
			return map("ok", true);
		});
	}
}
