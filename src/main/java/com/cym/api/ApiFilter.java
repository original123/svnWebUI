package com.cym.api;

import org.noear.solon.annotation.Component;
import org.noear.solon.annotation.Inject;
import org.noear.solon.core.handle.Context;
import org.noear.solon.core.handle.Filter;
import org.noear.solon.core.handle.FilterChain;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.cym.model.User;

import cn.hutool.json.JSONUtil;

/** 新接口统一入口：登录检查、管理员检查、跨站防护、错误格式；同时关闭旧页面 */
@Component(index = -10)
public class ApiFilter implements Filter {
	static final Logger logger = LoggerFactory.getLogger(ApiFilter.class);
	static final String USER = "apiUser";
	@Inject
	Auth auth;
	@Inject("${project.legacyPages:false}")
	boolean legacyPages;

	@Override
	public void doFilter(Context ctx, FilterChain chain) throws Throwable {
		String path = ctx.path();
		ctx.headerSet("X-Content-Type-Options", "nosniff");
		ctx.headerSet("X-Frame-Options", "DENY");
		ctx.headerSet("Referrer-Policy", "same-origin");
		if (!legacyPages && path.toLowerCase().contains("adminpage")) {
			ctx.status(404);
			ctx.output("旧页面已关闭");
			return;
		}
		if (!path.startsWith("/api/")) {
			chain.doFilter(ctx);
			return;
		}
		ctx.headerSet("Cache-Control", "no-store");
		try {
			boolean get = "GET".equals(ctx.method());
			if (!get && (!"POST".equals(ctx.method()) || !"svnwebui".equals(ctx.header("X-Requested-With")))) {
				throw new ApiException(403, "请求来源不对");
			}
			User user = auth.current(ctx);
			ctx.attrSet(USER, user);
			boolean open = path.equals("/api/boot") || path.equals("/api/login") || path.equals("/api/setup");
			if (!open && user == null) {
				throw new ApiException(401, "请先登录");
			}
			boolean self = open || path.equals("/api/logout") || path.equals("/api/me") || path.startsWith("/api/me/");
			if (!self && (user.getType() == null || user.getType() != 1)) {
				throw new ApiException(403, "只有管理员可以操作");
			}
			chain.doFilter(ctx);
		} catch (Throwable e) {
			Throwable c = e;
			while (c != null && !(c instanceof ApiException)) {
				c = c.getCause();
			}
			if (c == null) {
				logger.error("接口出错 " + path, e);
			}
			ctx.status(c == null ? 500 : ((ApiException) c).status);
			ctx.outputAsJson(JSONUtil.createObj().set("err", c == null ? "服务出错了，请查看日志" : c.getMessage()).toString());
		}
	}
}
