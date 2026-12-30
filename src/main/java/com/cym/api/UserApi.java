package com.cym.api;

import java.util.ArrayList;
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

import com.cym.model.Group;
import com.cym.model.GroupGroup;
import com.cym.model.GroupUser;
import com.cym.model.ProjectOwner;
import com.cym.model.RepositoryGroup;
import com.cym.model.RepositoryUser;
import com.cym.model.User;
import com.cym.service.UserService;
import com.cym.sqlhelper.utils.ConditionAndWrapper;
import com.cym.utils.SvnAdminUtils;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;

/** 人员和角色 */
@Controller
@Mapping("/api")
public class UserApi extends ApiBase {
	@Inject
	Auth auth;
	@Inject
	UserService userService;
	@Inject
	SvnAdminUtils svnAdminUtils;

	static String checkName(String name) {
		if (!name.matches("[A-Za-z0-9][A-Za-z0-9_.-]{1,31}")) {
			throw new ApiException("账号“" + name + "”不符合要求：2 到 32 位，只能用字母、数字、点、横线和下划线");
		}
		if ("svnwebui".equalsIgnoreCase(name)) {
			throw new ApiException("这个账号名是系统保留的，请换一个");
		}
		return name;
	}

	private Group group(String id) {
		Group g = sqlHelper.findById(id, Group.class);
		if (g == null) {
			throw new ApiException("角色不存在");
		}
		return g;
	}

	private void setRole(String userId, String roleId) {
		sqlHelper.deleteByQuery(new ConditionAndWrapper().eq(GroupUser::getUserId, userId), GroupUser.class);
		if (!roleId.isEmpty()) {
			GroupUser gu = new GroupUser();
			gu.setUserId(userId);
			gu.setGroupId(group(roleId).getId());
			sqlHelper.insert(gu);
		}
	}

	private String roleOf(String userId) {
		List<GroupUser> l = list(GroupUser.class, new ConditionAndWrapper().eq(GroupUser::getUserId, userId));
		return l.isEmpty() ? "" : l.get(0).getGroupId();
	}

	@Get
	@Mapping("/users")
	public Map<String, Object> users() {
		List<Object> us = new ArrayList<>(), rs = new ArrayList<>();
		List<GroupUser> gu = sqlHelper.findAll(GroupUser.class);
		// 旧数据里角色可以有上级角色，all 是连同上级一起算的
		Map<String, Set<String>> all = permService.groupsOfUser();
		for (User u : sqlHelper.findAll(User.class)) {
			List<String> roles = new ArrayList<>();
			for (GroupUser g : gu) {
				if (g.getUserId().equals(u.getId())) {
					roles.add(g.getGroupId());
				}
			}
			us.add(map("all", all.getOrDefault(u.getId(), new HashSet<>()), "id", u.getId(), "name", u.getName(), "trueName", u.getTrueName() == null ? "" : u.getTrueName(), "admin", admin(u), "active", active(u), "roles", roles, "weak",
					active(u) && Auth.weak(u.getName(), u.getPass())));
		}
		for (Group g : sqlHelper.findAll(Group.class)) {
			rs.add(map("id", g.getId(), "name", g.getName()));
		}
		return map("users", us, "roles", rs);
	}

	/** 新建和批量新建，返回一次性显示的密码 */
	@Post
	@Mapping("/users/create")
	public List<Object> create(Context ctx) {
		JSONObject b = body(ctx);
		JSONArray items = b.getJSONArray("items");
		String roleId = str(b, "roleId", 64);
		if (items == null || items.isEmpty() || items.size() > 500) {
			throw new ApiException("请填写要新建的账号，一次最多 500 个");
		}
		return tx(() -> {
			if (!roleId.isEmpty()) {
				group(roleId);
			}
			List<User> add = new ArrayList<>();
			Set<String> seen = new HashSet<>();
			for (User u : sqlHelper.findAll(User.class)) {
				seen.add(u.getName().toLowerCase());
			}
			for (int i = 0; i < items.size(); i++) {
				JSONObject o = items.getJSONObject(i);
				User u = new User();
				u.setName(checkName(str(o, "name", 32)));
				u.setTrueName(str(o, "trueName", 30));
				if (!seen.add(u.getName().toLowerCase())) {
					throw new ApiException("账号“" + u.getName() + "”已经有了，没有新建任何账号");
				}
				u.setPass(Auth.randomPassword());
				u.setType(0);
				add.add(u);
			}
			List<Object> res = new ArrayList<>();
			for (User u : add) {
				sqlHelper.insert(u);
				setRole(u.getId(), roleId);
				res.add(map("name", u.getName(), "trueName", u.getTrueName(), "pass", u.getPass()));
				log(ctx, "新建账号 " + show(u) + "（" + u.getName() + "）");
			}
			configService.refresh();
			return res;
		});
	}

	@Post
	@Mapping("/users/save")
	public Map<String, Object> save(Context ctx) {
		JSONObject b = body(ctx);
		return tx(() -> {
			User u = user(b.getStr("id"));
			String before = show(u);
			String roleId = str(b, "roleId", 64), tn = str(b, "trueName", 30);
			boolean adm = b.getBool("admin", false);
			if (admin(u) && !adm) {
				keepAdmin(u);
			}
			if (!roleId.isEmpty()) {
				group(roleId);
			}
			String old = roleOf(u.getId());
			if (!tn.equals(u.getTrueName() == null ? "" : u.getTrueName())) {
				log(ctx, u.getName() + " 的姓名改为 " + (tn.isEmpty() ? "空" : tn));
			}
			if (adm != admin(u)) {
				log(ctx, before + (adm ? " 设为页面管理员" : " 取消页面管理员"));
			}
			if (!roleId.equals(old)) {
				log(ctx, before + " 的角色改为 " + (roleId.isEmpty() ? "无" : group(roleId).getName()));
				setRole(u.getId(), roleId);
			}
			u.setTrueName(tn);
			if (adm && !admin(u)) {
				u.setAllowLogin(1);
			}
			u.setType(adm ? 1 : 0);
			sqlHelper.updateById(u);
			configService.refresh();
			return map("ok", true);
		});
	}

	private void keepAdmin(User except) {
		for (User u : sqlHelper.findAll(User.class)) {
			if (admin(u) && active(u) && canLogin(u) && !u.getId().equals(except.getId())) {
				return;
			}
		}
		throw new ApiException("至少要保留一个在用的管理员");
	}

	/** 停用后立即不能登录。重新启用时发新密码，旧密码不恢复 */
	@Post
	@Mapping("/users/state")
	public List<Object> state(Context ctx) {
		JSONObject b = body(ctx);
		boolean on = b.getBool("active", false);
		return tx(() -> {
			User u = user(b.getStr("id"));
			if (!on && admin(u)) {
				keepAdmin(u);
			}
			List<Object> res = new ArrayList<>();
			if (on != active(u)) {
				u.setOpen(on ? 0 : 1);
				u.setPass(Auth.randomPassword());
				if (on) {
					res.add(map("name", u.getName(), "trueName", u.getTrueName(), "pass", u.getPass()));
				}
				sqlHelper.updateById(u);
				configService.refresh();
				auth.kick(u.getId(), null);
				log(ctx, (on ? "启用账号 " : "停用账号 ") + show(u));
			}
			return res;
		});
	}

	@Post
	@Mapping("/users/reset")
	public List<Object> reset(Context ctx) {
		JSONArray ids = body(ctx).getJSONArray("ids");
		if (ids == null || ids.isEmpty()) {
			throw new ApiException("请选择要重设密码的人");
		}
		return tx(() -> {
			List<User> us = new ArrayList<>();
			for (int i = 0; i < ids.size(); i++) {
				User u = user(ids.getStr(i));
				if (!active(u)) {
					throw new ApiException(show(u) + " 已停用，请先启用");
				}
				us.add(u);
			}
			List<Object> res = new ArrayList<>();
			for (User u : us) {
				u.setPass(Auth.randomPassword());
				sqlHelper.updateById(u);
				res.add(map("name", u.getName(), "trueName", u.getTrueName(), "pass", u.getPass()));
				log(ctx, "重设 " + show(u) + " 的密码");
			}
			configService.refresh();
			String mine = ctx.cookie(Auth.COOKIE);
			for (User u : us) {
				auth.kick(u.getId(), u.getId().equals(me(ctx).getId()) ? mine : null);
			}
			return res;
		});
	}

	@Post
	@Mapping("/roles/save")
	public Map<String, Object> saveRole(Context ctx) {
		JSONObject b = body(ctx);
		String name = str(b, "name", 20), id = b.getStr("id", "");
		if (name.isEmpty()) {
			throw new ApiException("请填写角色名称");
		}
		return tx(() -> {
			for (Group g : sqlHelper.findAll(Group.class)) {
				if (g.getName().equals(name) && !g.getId().equals(id)) {
					throw new ApiException("已经有同名角色");
				}
			}
			Group g = id.isEmpty() ? new Group() : group(id);
			log(ctx, id.isEmpty() ? "新建角色 " + name : "角色 " + g.getName() + " 改名为 " + name);
			g.setName(name);
			sqlHelper.insertOrUpdate(g);
			return map("id", g.getId());
		});
	}

	@Post
	@Mapping("/roles/delete")
	public Map<String, Object> deleteRole(Context ctx) {
		String id = body(ctx).getStr("id");
		return tx(() -> {
			Group g = group(id);
			if (!list(GroupUser.class, new ConditionAndWrapper().eq(GroupUser::getGroupId, id)).isEmpty()) {
				throw new ApiException("还有人在用这个角色，请先给他们换角色");
			}
			if (!list(GroupGroup.class, new ConditionAndWrapper().eq(GroupGroup::getMasterGroupId, id)).isEmpty()) {
				throw new ApiException("还有下级角色在用它的权限，不能删除");
			}
			sqlHelper.deleteById(id, Group.class);
			sqlHelper.deleteByQuery(new ConditionAndWrapper().eq(RepositoryGroup::getGroupId, id), RepositoryGroup.class);
			sqlHelper.deleteByQuery(new ConditionAndWrapper().eq(GroupGroup::getSlaveGroupId, id), GroupGroup.class);
			sqlHelper.deleteByQuery(new ConditionAndWrapper().eq(GroupGroup::getMasterGroupId, id), GroupGroup.class);
			configService.refresh();
			log(ctx, "删除角色 " + g.getName());
			return map("ok", true);
		});
	}

	/** 彻底删除只允许对已停用的账号做，权限和负责人登记一起清掉 */
	@Post
	@Mapping("/users/delete")
	public Map<String, Object> delete(Context ctx) {
		return tx(() -> {
			User u = user(body(ctx).getStr("id"));
			if (active(u)) {
				throw new ApiException("请先停用再删除");
			}
			sqlHelper.deleteByQuery(new ConditionAndWrapper().eq(RepositoryUser::getUserId, u.getId()), RepositoryUser.class);
			for (ProjectOwner p : sqlHelper.findAll(ProjectOwner.class)) {
				List<String> ms = new ArrayList<>(java.util.Arrays.asList((p.getMemberIds() == null ? "" : p.getMemberIds()).split(",")));
				if (u.getId().equals(p.getOwnerId()) || ms.contains(u.getId())) {
					ms.remove(u.getId());
					p.setMemberIds(String.join(",", ms));
					p.setOwnerId(u.getId().equals(p.getOwnerId()) ? "" : p.getOwnerId());
					sqlHelper.updateById(p);
				}
			}
			userService.deleteById(u.getId());
			configService.refresh();
			log(ctx, "删除账号 " + show(u) + "（" + u.getName() + "）");
			return map("ok", true);
		});
	}
}
