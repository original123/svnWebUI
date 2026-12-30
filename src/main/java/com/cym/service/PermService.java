package com.cym.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.noear.solon.annotation.Component;
import org.noear.solon.annotation.Inject;

import com.cym.model.GroupGroup;
import com.cym.model.GroupUser;
import com.cym.model.Repository;
import com.cym.model.RepositoryGroup;
import com.cym.model.RepositoryUser;
import com.cym.model.User;
import com.cym.sqlhelper.utils.ConditionAndWrapper;
import com.cym.sqlhelper.utils.SqlHelper;

/**
 * 目录权限计算。
 * 规则：越靠近目标目录的设置越优先；同一个目录上，个人设置优先于角色设置；都没有就用仓库的全员默认权限。
 * 生成 authz 时直接展开到每个人，不写 @组，因为 svn 对同一节里命中的多行取并集，会让个人的“看不到”失效。
 */
@Component
public class PermService {
	@Inject
	SqlHelper sqlHelper;

	public static int rank(String level) {
		return "rw".equals(level) ? 2 : "r".equals(level) ? 1 : 0;
	}

	public static String level(int rank) {
		return rank == 2 ? "rw" : rank == 1 ? "r" : "no";
	}

	public static boolean isLevel(String level) {
		return "rw".equals(level) || "r".equals(level) || "no".equals(level);
	}

	/** 统一成 /a/b 形式；含有会破坏 authz 格式的字符时返回 null */
	public static String normPath(String path) {
		if (path == null || !path.startsWith("/") || path.length() > 1000) {
			return null;
		}
		for (int i = 0; i < path.length(); i++) {
			char c = path.charAt(i);
			if (c < 32 || c == 127 || c == '[' || c == ']' || c == '\\') {
				return null;
			}
		}
		StringBuilder sb = new StringBuilder();
		for (String s : path.split("/")) {
			if (s.isEmpty()) {
				continue;
			}
			if (s.equals(".") || s.equals("..")) {
				return null;
			}
			sb.append('/').append(s);
		}
		return sb.length() == 0 ? "/" : sb.toString();
	}

	/** 一个仓库的权限快照 */
	public static class Snapshot {
		public Repository repository;
		/** 路径 → 用户 id → 权限 */
		public Map<String, Map<String, String>> byUser = new HashMap<>();
		/** 路径 → 角色 id → 权限 */
		public Map<String, Map<String, String>> byGroup = new HashMap<>();
		public Map<String, Set<String>> groupsOfUser = new HashMap<>();

		/** 只看这一个目录上的设置，没有设置返回 null */
		String own(String userId, String path) {
			Map<String, String> u = byUser.get(path);
			if (u != null && u.containsKey(userId)) {
				return u.get(userId);
			}
			Map<String, String> g = byGroup.get(path);
			Integer best = null;
			if (g != null) {
				for (String gid : groupsOfUser.getOrDefault(userId, new HashSet<>())) {
					if (g.containsKey(gid)) {
						best = Math.max(best == null ? 0 : best, rank(g.get(gid)));
					}
				}
			}
			if (best != null) {
				return level(best);
			}
			return "/".equals(path) ? level(rank(repository.getAllPermission())) : null;
		}

		String cap(String level) {
			return Boolean.TRUE.equals(repository.getReadOnly()) && "rw".equals(level) ? "r" : level;
		}

		public String effective(String userId, String path) {
			if (!Boolean.TRUE.equals(repository.getEnable())) {
				return "no";
			}
			for (String p = path;; p = p.lastIndexOf('/') <= 0 ? "/" : p.substring(0, p.lastIndexOf('/'))) {
				String l = own(userId, p);
				if (l != null) {
					return cap(l);
				}
			}
		}

		public Set<String> paths() {
			Set<String> s = new TreeSet<>(byUser.keySet());
			s.addAll(byGroup.keySet());
			s.add("/");
			return s;
		}
	}

	public Snapshot snapshot(Repository repository) {
		Snapshot s = new Snapshot();
		s.repository = repository;
		for (RepositoryUser r : sqlHelper.findListByQuery(new ConditionAndWrapper().eq(RepositoryUser::getRepositoryId, repository.getId()), RepositoryUser.class)) {
			put(s.byUser, r.getPath(), r.getUserId(), r.getPermission());
		}
		for (RepositoryGroup r : sqlHelper.findListByQuery(new ConditionAndWrapper().eq(RepositoryGroup::getRepositoryId, repository.getId()), RepositoryGroup.class)) {
			put(s.byGroup, r.getPath(), r.getGroupId(), r.getPermission());
		}
		s.groupsOfUser = groupsOfUser();
		return s;
	}

	private void put(Map<String, Map<String, String>> m, String path, String id, String level) {
		String p = normPath(path);
		if (p != null) {
			// 历史数据里同一目录可能有重复授权，取较大的，和 svn 原来的并集结果一致
			m.computeIfAbsent(p, k -> new HashMap<>()).merge(id, level(rank(level)), (a, b) -> level(Math.max(rank(a), rank(b))));
		}
	}

	/** 用户 → 所有角色（含上级角色） */
	public Map<String, Set<String>> groupsOfUser() {
		Map<String, Set<String>> parents = new HashMap<>();
		for (GroupGroup g : sqlHelper.findAll(GroupGroup.class)) {
			parents.computeIfAbsent(g.getSlaveGroupId(), k -> new HashSet<>()).add(g.getMasterGroupId());
		}
		Map<String, Set<String>> res = new HashMap<>();
		for (GroupUser gu : sqlHelper.findAll(GroupUser.class)) {
			List<String> todo = new ArrayList<>();
			todo.add(gu.getGroupId());
			Set<String> seen = res.computeIfAbsent(gu.getUserId(), k -> new HashSet<>());
			while (!todo.isEmpty()) {
				String id = todo.remove(todo.size() - 1);
				if (seen.add(id)) {
					todo.addAll(parents.getOrDefault(id, new HashSet<>()));
				}
			}
		}
		return res;
	}

	/** 生成 authz。superUser 是程序内部账号，用于读取目录 */
	public List<String> renderAuthz(Collection<Repository> repositories, Collection<User> activeUsers, String superUser) {
		List<String> lines = new ArrayList<>();
		lines.add("# 由 svnWebUI 生成，请勿手改");
		for (Repository repository : repositories) {
			Snapshot s = snapshot(repository);
			boolean on = Boolean.TRUE.equals(repository.getEnable());
			for (String path : on ? s.paths() : new TreeSet<>(java.util.Collections.singleton("/"))) {
				Map<String, String> sec = new LinkedHashMap<>();
				if ("/".equals(path)) {
					sec.put(superUser, Boolean.TRUE.equals(repository.getReadOnly()) ? "r" : "rw");
				}
				if (on) {
					for (User u : activeUsers) {
						String l = s.own(u.getId(), path);
						if (l != null) {
							sec.put(u.getName(), "no".equals(l) ? "" : s.cap(l));
						}
					}
				}
				if (sec.isEmpty()) {
					continue;
				}
				lines.add("");
				lines.add("[" + repository.getName() + ":" + path + "]");
				sec.forEach((k, v) -> lines.add((k + " = " + v).trim()));
			}
		}
		return lines;
	}
}
