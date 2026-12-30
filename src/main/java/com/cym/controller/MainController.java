package com.cym.controller;

import java.io.File;
import java.io.IOException;

import org.noear.solon.annotation.Controller;
import org.noear.solon.annotation.Inject;
import org.noear.solon.annotation.Mapping;
import org.noear.solon.core.handle.Context;
import org.noear.solon.core.handle.UploadedFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.cym.config.HomeConfig;
import com.cym.config.InitConfig;
import com.cym.utils.BaseController;
import com.cym.utils.JarUtil;
import com.cym.utils.JsonResult;
import com.cym.utils.SystemTool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.resource.ResourceUtil;

@Controller
@Mapping("")
public class MainController extends BaseController {
	static Logger logger = LoggerFactory.getLogger(MainController.class);
	@Inject
	InitConfig projectConfig;

	@Inject
	HomeConfig homeConfig;

	@Mapping("/")
	public void jump(Context ctx) {
		ctx.headerSet("Cache-Control", "no-cache");
		ctx.headerSet("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; frame-ancestors 'none'");
		if (ResourceUtil.getResource("static/ui/index.html") == null) {
			ctx.status(500);
			ctx.outputAsHtml("安装包里没有网页文件。请先在 web 目录执行 npm ci 和 npm run build，再重新打包。");
			return;
		}
		ctx.outputAsHtml(ResourceUtil.readUtf8Str("static/ui/index.html"));
	}

	@Mapping("/adminPage/main/upload")
	public JsonResult upload(Context context, UploadedFile file) {
		try {
			File temp = new File(FileUtil.getTmpDir() + File.separator + file.getName().replace("..", ""));
			file.transferTo(temp);

			return renderSuccess(temp.getPath().replace("\\", "/"));
		} catch (IllegalStateException | IOException e) {
			logger.error(e.getMessage(), e);
		}

		return renderError();
	}

}
