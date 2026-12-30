package com.cym.api;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.noear.solon.annotation.Controller;
import org.noear.solon.annotation.Get;
import org.noear.solon.annotation.Inject;
import org.noear.solon.annotation.Mapping;
import org.noear.solon.annotation.Post;
import org.noear.solon.core.handle.Context;

import com.cym.controller.ConfigController;
import com.cym.model.Group;
import com.cym.model.OpLog;
import com.cym.model.ProjectOwner;
import com.cym.model.Repository;
import com.cym.model.RepositoryGroup;
import com.cym.model.RepositoryUser;
import com.cym.model.User;
import com.cym.service.Backup;
import com.cym.service.PermService;
import com.cym.service.RepositoryService;
import com.cym.service.SvnRead;
import com.cym.service.SvnServe;
import com.cym.sqlhelper.bean.Page;
import com.cym.sqlhelper.bean.Sort;
import com.cym.sqlhelper.bean.Sort.Direction;
import com.cym.sqlhelper.utils.ConditionAndWrapper;
import com.cym.utils.Cmd;
import com.cym.utils.JsonResult;
import com.cym.utils.PathUtls;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;

/** 仓库、目录权限、项目负责人、记录、服务设置 */
@Controller
@Mapping("/api")
public class RepoApi extends ApiBase {
	@Inject
	RepositoryService repositoryService;
	@Inject
	SvnRead svnRead;
	@Inject
	SvnServe svnServe;
	@Inject
	Backup backup;
	@Inject
	PathUtls pathUtls;
	@Inject
	ConfigController configController;

	@Get
	@Mapping("/repos")
	public List<Object> repos() {
		String base = pathUtls.buildUrl(settingService.get("port"));
		List<Object> res = new ArrayList<>();
		for (Repository r : sqlHelper.findAll(Repository.class)) {
			boolean exists = svnRead.dir(r).isDirectory();
			res.add(map("id", r.getId(), "name", r.getName(), "mark", r.getMark() == null ? "" : r.getMark(), "enable", Boolean.TRUE.equals(r.getEnable()), "all", PermService.level(PermService.rank(r.getAllPermission())), "readOnly",
					Boolean.TRUE.equals(r.getReadOnly()), "url", base + "/" + r.getName(), "exists", exists, "rev", exists ? svnRead.youngest(r) : -1));
		}
		return res;
	}

	/** 仓库和 authz、passwd 放在同一个目录，这些名字不能给仓库用 */
	private static void checkRepoName(String name) {
		if (!name.matches("[A-Za-z0-9][A-Za-z0-9_.-]*")) {
			throw new ApiException("仓库名只能用字母、数字、点、横线和下划线");
		}
		if (name.toLowerCase().matches("(authz|passwd|httpdpasswd)(\\.tmp)?")) {
			throw new ApiException("这个名字是系统保留的，请换一个");
		}
	}

	@Post
	@Mapping("/repos/create")
	public Map<String, Object> create(Context ctx) {
		String name = str(body(ctx), "name", 64);
		checkRepoName(name);
		synchronized (LOCK) {
			if (repositoryService.getByName(name, null) != null) {
				throw new ApiException("已经有同名仓库");
			}
			if (repositoryService.hasDir(name)) {
				throw new ApiException("服务器上已有这个仓库目录，请用“扫描已有仓库”添加");
			}
			Repository r = new Repository();
			r.setName(name);
			Cmd c = Cmd.run(60, "svnadmin", "create", svnRead.dir(r).getPath());
			if (!c.ok() || svnRead.youngest(r) < 0) {
				throw new ApiException("仓库创建失败，请确认服务器装了 Subversion 且目录可写：" + c.out.trim());
			}
			return tx(() -> {
				sqlHelper.insertOrUpdate(r);
				configService.refresh();
				log(ctx, "新建仓库 " + name);
				return map("id", r.getId());
			});
		}
	}

	/** 把放在 repo 目录下、还没登记的仓库加进来。默认没人能访问，要再设权限 */
	@Post
	@Mapping("/repos/scan")
	public Map<String, Object> scan(Context ctx) {
		synchronized (LOCK) {
			Set<String> known = new HashSet<>();
			for (Repository r : sqlHelper.findAll(Repository.class)) {
				known.add(r.getName());
			}
			List<Repository> add = new ArrayList<>();
			List<String> added = new ArrayList<>(), bad = new ArrayList<>();
			File[] fs = svnRead.root().listFiles(f -> new File(f, "db").isDirectory());
			for (File f : fs == null ? new File[0] : fs) {
				if (known.contains(f.getName())) {
					continue;
				}
				Repository r = new Repository();
				r.setName(f.getName());
				try {
					checkRepoName(f.getName());
				} catch (ApiException e) {
					bad.add(f.getName() + "（" + e.getMessage() + "）");
					continue;
				}
				if (svnRead.youngest(r) < 0) {
					bad.add(f.getName() + "（不是完整的仓库，或没有读取权限）");
					continue;
				}
				add.add(r);
				added.add(f.getName());
			}
			return tx(() -> {
				for (Repository r : add) {
					sqlHelper.insertOrUpdate(r);
					log(ctx, "登记已有仓库 " + r.getName());
				}
				configService.refresh();
				return map("added", added, "bad", bad);
			});
		}
	}

	@Post
	@Mapping("/repos/save")
	public Map<String, Object> saveRepo(Context ctx) {
		JSONObject b = body(ctx);
		return tx(() -> {
			Repository r = repo(b.getStr("id"));
			// 只改提交上来的字段，两个管理员同时改不同设置时不会互相覆盖
			String mark = b.containsKey("mark") ? str(b, "mark", 100) : r.getMark(), old = PermService.level(PermService.rank(r.getAllPermission())), all = b.getStr("all", old);
			boolean en = b.getBool("enable", Boolean.TRUE.equals(r.getEnable())), ro = b.getBool("readOnly", Boolean.TRUE.equals(r.getReadOnly()));
			if (!PermService.isLevel(all)) {
				throw new ApiException("权限值不对");
			}
			if (!all.equals(old)) {
				log(ctx, "仓库 " + r.getName() + " 的默认权限：" + cn(old) + " → " + cn(all));
				r.setAllPermission(all);
			}
			if (en != Boolean.TRUE.equals(r.getEnable())) {
				log(ctx, (en ? "启用仓库 " : "停用仓库 ") + r.getName());
			}
			if (ro != Boolean.TRUE.equals(r.getReadOnly())) {
				log(ctx, "仓库 " + r.getName() + (ro ? " 设为只读" : " 取消只读"));
			}
			if (!all.equals(old) || en != Boolean.TRUE.equals(r.getEnable()) || ro != Boolean.TRUE.equals(r.getReadOnly())) {
				bump(r);
			}
			r.setMark(mark);
			r.setEnable(en);
			r.setReadOnly(ro);
			sqlHelper.updateById(r);
			configService.refresh();
			return map("ok", true);
		});
	}

	/** 只去掉登记和权限，不删除服务器上的仓库文件 */
	@Post
	@Mapping("/repos/remove")
	public Map<String, Object> removeRepo(Context ctx) {
		JSONObject b = body(ctx);
		return tx(() -> {
			Repository r = repo(b.getStr("id"));
			if (!r.getName().equals(b.getStr("confirm"))) {
				throw new ApiException("输入的仓库名不一致");
			}
			sqlHelper.deleteById(r.getId(), Repository.class);
			sqlHelper.deleteByQuery(new ConditionAndWrapper().eq(RepositoryUser::getRepositoryId, r.getId()), RepositoryUser.class);
			sqlHelper.deleteByQuery(new ConditionAndWrapper().eq(RepositoryGroup::getRepositoryId, r.getId()), RepositoryGroup.class);
			sqlHelper.deleteByQuery(new ConditionAndWrapper().eq(ProjectOwner::getRepositoryId, r.getId()), ProjectOwner.class);
			configService.refresh();
			log(ctx, "移除仓库 " + r.getName() + "，服务器上的文件保留");
			return map("ok", true);
		});
	}

	@Get
	@Mapping("/dirs")
	public List<String> dirs(Context ctx) {
		return svnRead.dirs(repo(ctx.param("repoId")), path(ctx.param("path")));
	}

	private String path(String p) {
		String n = PermService.normPath(p == null || p.isEmpty() ? "/" : p);
		if (n == null) {
			throw new ApiException("目录名里有不支持的字符（方括号、反斜杠或换行），请先改名");
		}
		return n;
	}

	private String ver(String repoId) {
		String v = settingService.get("permVer." + repoId);
		return v == null ? "0" : v;
	}

	/** 权限版本加一，正在别处编辑的人保存时会得到提醒 */
	private String bump(Repository r) {
		String v = String.valueOf(Long.parseLong(ver(r.getId())) + 1);
		settingService.set("permVer." + r.getId(), v);
		return v;
	}

	@Get
	@Mapping("/perm")
	public Map<String, Object> perm(Context ctx) {
		synchronized (LOCK) {
			Repository r = repo(ctx.param("repoId"));
			PermService.Snapshot snap = permService.snapshot(r);
			List<Object> rows = new ArrayList<>();
			snap.byUser.forEach((p, m) -> m.forEach((id, l) -> rows.add(map("type", "user", "id", id, "path", p, "level", l))));
			snap.byGroup.forEach((p, m) -> m.forEach((id, l) -> rows.add(map("type", "role", "id", id, "path", p, "level", l))));
			Map<String, List<String>> seen = new HashMap<>();
			List<String> gone = new ArrayList<>();
			for (String p : snap.paths()) {
				if (!"/".equals(p) && !svnRead.exists(r, p, seen, true)) {
					gone.add(p);
				}
			}
			return map("ver", ver(r.getId()), "all", PermService.level(PermService.rank(r.getAllPermission())), "readOnly", Boolean.TRUE.equals(r.getReadOnly()), "enable",
					Boolean.TRUE.equals(r.getEnable()), "dirs", svnRead.dirs(r, "/"), "rows", rows, "gone", gone);
		}
	}

	private static String cn(String level) {
		return level == null ? "跟随上级" : "rw".equals(level) ? "可改" : "r".equals(level) ? "只看" : "看不到";
	}

	/** changes: [{type,id,path,level}]，level 为空表示恢复跟随 */
	@Post
	@Mapping("/perm/save")
	public Map<String, Object> savePerm(Context ctx) {
		JSONObject b = body(ctx);
		JSONArray cs = b.getJSONArray("changes");
		return tx(() -> {
			Repository r = repo(b.getStr("repoId"));
			if (!ver(r.getId()).equals(b.getStr("ver"))) {
				throw new ApiException(409, "别人刚改过这个仓库的权限，请刷新后再改");
			}
			if (cs == null || cs.isEmpty() || cs.size() > 5000) {
				throw new ApiException("没有要保存的修改");
			}
			// 先全部检查，再写入
			List<String[]> ok = new ArrayList<>();
			Map<String, String> names = new HashMap<>();
			for (int i = 0; i < cs.size(); i++) {
				JSONObject c = cs.getJSONObject(i);
				String type = c.getStr("type"), id = c.getStr("id"), lv = c.getStr("level"), p = path(c.getStr("path"));
				if (lv != null && !PermService.isLevel(lv)) {
					throw new ApiException("权限值不对");
				}
				if ("user".equals(type)) {
					names.computeIfAbsent(id, k -> show(user(k)));
				} else if ("role".equals(type)) {
					Group g = id == null ? null : sqlHelper.findById(id, Group.class);
					if (g == null) {
						throw new ApiException("角色不存在");
					}
					names.put(id, "角色 " + g.getName());
				} else {
					throw new ApiException("数据格式不对");
				}
				ok.add(new String[] { type, id, p, lv });
			}
			for (String[] c : ok) {
				boolean u = "user".equals(c[0]);
				String old = null;
				if (u) {
					ConditionAndWrapper w = new ConditionAndWrapper().eq(RepositoryUser::getRepositoryId, r.getId()).eq(RepositoryUser::getUserId, c[1]);
					for (RepositoryUser x : list(RepositoryUser.class, w)) {
						if (c[2].equals(PermService.normPath(x.getPath()))) {
							old = x.getPermission();
							sqlHelper.deleteById(x.getId(), RepositoryUser.class);
						}
					}
					if (c[3] != null) {
						RepositoryUser x = new RepositoryUser();
						x.setRepositoryId(r.getId());
						x.setUserId(c[1]);
						x.setPath(c[2]);
						x.setPermission(c[3]);
						sqlHelper.insert(x);
					}
				} else {
					ConditionAndWrapper w = new ConditionAndWrapper().eq(RepositoryGroup::getRepositoryId, r.getId()).eq(RepositoryGroup::getGroupId, c[1]);
					for (RepositoryGroup x : list(RepositoryGroup.class, w)) {
						if (c[2].equals(PermService.normPath(x.getPath()))) {
							old = x.getPermission();
							sqlHelper.deleteById(x.getId(), RepositoryGroup.class);
						}
					}
					if (c[3] != null) {
						RepositoryGroup x = new RepositoryGroup();
						x.setRepositoryId(r.getId());
						x.setGroupId(c[1]);
						x.setPath(c[2]);
						x.setPermission(c[3]);
						sqlHelper.insert(x);
					}
				}
				log(ctx, names.get(c[1]) + " 在 " + r.getName() + ("/".equals(c[2]) ? " 整个仓库" : c[2]) + "：" + cn(old) + " → " + cn(c[3]));
			}
			String v = bump(r);
			configService.refresh();
			return map("ver", v);
		});
	}

	/** 两级目录和负责人登记 */
	@Get
	@Mapping("/owners")
	public Map<String, Object> owners(Context ctx) {
		Repository r = repo(ctx.param("repoId"));
		Map<String, ProjectOwner> m = new HashMap<>();
		for (ProjectOwner p : list(ProjectOwner.class, new ConditionAndWrapper().eq(ProjectOwner::getRepositoryId, r.getId()))) {
			m.put(p.getPath(), p);
		}
		List<Object> res = new ArrayList<>();
		for (String top : svnRead.dirs(r, "/")) {
			List<Object> kids = new ArrayList<>();
			for (String k : svnRead.dirs(r, "/" + top)) {
				ProjectOwner p = m.get("/" + top + "/" + k);
				List<String> ms = new ArrayList<>();
				if (p != null && p.getMemberIds() != null) {
					for (String s : p.getMemberIds().split(",")) {
						if (!s.isEmpty()) {
							ms.add(s);
						}
					}
				}
				kids.add(map("name", k, "path", "/" + top + "/" + k, "owner", p == null || p.getOwnerId() == null ? "" : p.getOwnerId(), "members", ms, "status",
						p == null || p.getStatus() == null ? "" : p.getStatus()));
			}
			res.add(map("name", top, "items", kids));
		}
		return map("tops", res);
	}

	@Post
	@Mapping("/owners/save")
	public Map<String, Object> saveOwner(Context ctx) {
		JSONObject b = body(ctx);
		Repository r = repo(b.getStr("repoId"));
		String p = path(b.getStr("path"));
		if (!svnRead.exists(r, p, new HashMap<>(), false)) {
			throw new ApiException("仓库里没有这个目录，请刷新页面");
		}
		return tx(() -> {
			String ow = str(b, "owner", 64), st = str(b, "status", 10);
			if (!Arrays.asList("", "doing", "keep", "done").contains(st)) {
				throw new ApiException("状态不对");
			}
			List<String> ms = new ArrayList<>(), names = new ArrayList<>();
			JSONArray a = b.getJSONArray("members");
			for (int i = 0; a != null && i < a.size(); i++) {
				User u = user(a.getStr(i));
				if (!ms.contains(u.getId())) {
					ms.add(u.getId());
					names.add(show(u));
				}
			}
			String on = ow.isEmpty() ? "未指定" : show(user(ow));
			ProjectOwner o = null;
			for (ProjectOwner x : list(ProjectOwner.class, new ConditionAndWrapper().eq(ProjectOwner::getRepositoryId, r.getId()).eq(ProjectOwner::getPath, p))) {
				o = x;
			}
			if (o == null) {
				o = new ProjectOwner();
				o.setRepositoryId(r.getId());
				o.setPath(p);
			}
			o.setOwnerId(ow);
			o.setMemberIds(String.join(",", ms));
			o.setStatus(st);
			sqlHelper.insertOrUpdate(o);
			log(ctx, r.getName() + p + " 负责人：" + on + "；参与人：" + (names.isEmpty() ? "无" : String.join("、", names)));
			return map("ok", true);
		});
	}

	@Get
	@Mapping("/logs")
	public Map<String, Object> logs(Context ctx) {
		Page<OpLog> page = new Page<>();
		page.setCurr(Math.max(1, ctx.paramAsInt("page", 1)));
		page.setLimit(50);
		String kw = ctx.param("q");
		ConditionAndWrapper w = new ConditionAndWrapper();
		if (kw != null && !kw.trim().isEmpty()) {
			w.like(OpLog::getContent, kw.trim());
		}
		Page<?> p = sqlHelper.findPage(w, new Sort().add(OpLog::getId, Direction.DESC), page, OpLog.class);
		List<Object> res = new ArrayList<>();
		for (Object x : p.getRecords()) {
			OpLog l = (OpLog) x;
			res.add(map("time", l.getCreateTime(), "who", l.getOperator(), "text", l.getContent()));
		}
		return map("rows", res, "total", p.getCount());
	}

	@Get
	@Mapping("/commits")
	public List<Map<String, Object>> commits(Context ctx) {
		return svnRead.log(repo(ctx.param("repoId")), Math.min(200, Math.max(1, ctx.paramAsInt("limit", 50))));
	}

	@Get
	@Mapping("/service")
	public Map<String, Object> service() {
		String proto = settingService.get("protocol");
		boolean http = "http".equals(proto);
		boolean run = http ? configController.running() : svnServe.runningPid() != null;
		return map("running", run, "port", settingService.get("port"), "host", settingService.get("host") == null ? "" : settingService.get("host"), "protocol", proto, "url",
				pathUtls.buildUrl(settingService.get("port")), "backup", map("on", backup.enabled(), "dir", backup.dir, "running", backup.running(), "time", settingService.get("backup.time"),
						"ok", settingService.get("backup.ok"), "error", settingService.get("backup.error")));
	}

	@Post
	@Mapping("/service/backup")
	public Map<String, Object> backupNow(Context ctx) {
		if (!backup.runAsync()) {
			throw new ApiException(backup.enabled() ? "正在备份，请稍等" : "没有设置备份目录");
		}
		log(ctx, "手动备份");
		return map("ok", true);
	}

	@Post
	@Mapping("/service/save")
	public Map<String, Object> saveService(Context ctx) {
		JSONObject b = body(ctx);
		String port = str(b, "port", 5), host = str(b, "host", 100);
		if (!port.matches("\\d{2,5}") || Integer.parseInt(port) > 65535) {
			throw new ApiException("端口不对");
		}
		if (!host.matches("[A-Za-z0-9.:-]*")) {
			throw new ApiException("地址只能填 IP 或域名，不带 svn://");
		}
		synchronized (LOCK) {
			String old = settingService.get("port"), oldHost = settingService.get("host"), proto = settingService.get("protocol");
			boolean restart = b.getBool("restart", false) || !port.equals(old);
			if (restart) {
				JsonResult j = configController.stop();
				if (!j.isSuccess()) {
					throw new ApiException(j.getMsg() + "，设置没有改动");
				}
				j = configController.start(port, host, proto);
				if (!j.isSuccess()) {
					boolean back = configController.start(old, oldHost == null ? "" : oldHost, proto).isSuccess();
					throw new ApiException(j.getMsg() + (back ? "。已恢复原来的端口 " + old : "。原来的端口 " + old + " 也没能恢复，SVN 现在是停的，请检查服务器"));
				}
			} else {
				settingService.set("host", host);
			}
			log(ctx, "SVN 服务设置：地址 " + (host.isEmpty() ? "自动" : host) + "，端口 " + port + (restart ? "，已重启" : ""));
			return service();
		}
	}
}
