package com.cym.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import org.noear.solon.annotation.Inject;
import org.noear.solon.core.handle.Context;

import com.cym.model.OpLog;
import com.cym.model.Repository;
import com.cym.model.User;
import com.cym.service.ConfigService;
import com.cym.service.PermService;
import com.cym.service.SettingService;
import com.cym.sqlhelper.utils.ConditionAndWrapper;
import com.cym.sqlhelper.utils.JdbcTemplate;
import com.cym.sqlhelper.utils.SqlHelper;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;

public abstract class ApiBase {
	/** 所有写操作串行执行，避免数据库和 authz 不一致 */
	protected static final Object LOCK = new Object();
	@Inject
	protected SqlHelper sqlHelper;
	@Inject
	protected ConfigService configService;
	@Inject
	protected PermService permService;
	@Inject
	protected SettingService settingService;

	@Inject
	protected JdbcTemplate jdbcTemplate;

	/** 数据库整批提交后才替换权限文件；中途出错整批撤销。提交后、替换前崩溃的话，启动时会按数据库重新生成 */
	protected <T> T tx(Callable<T> work) {
		synchronized (LOCK) {
			try {
				return jdbcTemplate.transaction(work);
			} catch (Exception e) {
				if (!(e instanceof ApiException)) {
					// 可能是提交后替换文件失败，按数据库现状再生成一次
					try {
						configService.refresh();
					} catch (RuntimeException e2) {
						e.addSuppressed(e2);
					}
				}
				throw e instanceof RuntimeException ? (RuntimeException) e : new IllegalStateException(e);
			}
		}
	}

	protected static Map<String, Object> map(Object... kv) {
		Map<String, Object> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], kv[i + 1]);
		}
		return m;
	}

	protected JSONObject body(Context ctx) {
		try {
			String s = ctx.body();
			return s == null || s.trim().isEmpty() ? new JSONObject() : JSONUtil.parseObj(s);
		} catch (Exception e) {
			throw new ApiException("数据格式不对");
		}
	}

	protected String str(JSONObject b, String key, int max) {
		String s = b.getStr(key);
		s = s == null ? "" : s.trim();
		if (s.length() > max) {
			throw new ApiException("内容太长，最多 " + max + " 个字");
		}
		for (int i = 0; i < s.length(); i++) {
			if (s.charAt(i) < 32) {
				throw new ApiException("不能包含换行等特殊字符");
			}
		}
		return s;
	}

	protected User me(Context ctx) {
		return ctx.attr(ApiFilter.USER);
	}

	protected void log(Context ctx, String content) {
		User u = me(ctx);
		OpLog l = new OpLog();
		l.setOperator(u == null ? "" : show(u));
		l.setContent(content);
		sqlHelper.insert(l);
	}

	protected static String show(User u) {
		return u.getTrueName() == null || u.getTrueName().isEmpty() ? u.getName() : u.getTrueName();
	}

	protected static boolean active(User u) {
		return u.getOpen() != null && u.getOpen() == 0;
	}

	/** 旧版可以单独禁止某人登录页面 */
	protected static boolean canLogin(User u) {
		return u.getAllowLogin() == null || u.getAllowLogin() == 1;
	}

	protected static boolean admin(User u) {
		return u.getType() != null && u.getType() == 1;
	}

	protected Repository repo(String id) {
		Repository r = id == null ? null : sqlHelper.findById(id, Repository.class);
		if (r == null) {
			throw new ApiException("仓库不存在");
		}
		return r;
	}

	protected User user(String id) {
		User u = id == null ? null : sqlHelper.findById(id, User.class);
		if (u == null) {
			throw new ApiException("账号不存在");
		}
		return u;
	}

	protected <T> List<T> list(Class<T> c, ConditionAndWrapper w) {
		return sqlHelper.findListByQuery(w, c);
	}
}
