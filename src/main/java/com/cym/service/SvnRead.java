package com.cym.service;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import org.noear.solon.annotation.Component;
import org.noear.solon.annotation.Inject;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.cym.api.ApiException;
import com.cym.config.HomeConfig;
import com.cym.model.Repository;
import com.cym.utils.Cmd;

/** 直接读仓库文件（file://），不依赖 svn 服务是否启动 */
@Component
public class SvnRead {
	@Inject
	HomeConfig homeConfig;

	public File dir(Repository r) {
		return new File(homeConfig.home + "repo" + File.separator + r.getName());
	}

	public File root() {
		return new File(homeConfig.home + "repo");
	}

	/** 目录现在还在不在。seen 缓存已经读过的上级目录；file 为 true 时文件也算 */
	public boolean exists(Repository r, String path, Map<String, List<String>> seen, boolean file) {
		int i = path.lastIndexOf('/');
		String up = i <= 0 ? "/" : path.substring(0, i);
		if (!"/".equals(up) && !seen.containsKey(up) && !exists(r, up, seen, false)) {
			return false;
		}
		String name = path.substring(i + 1);
		return seen.computeIfAbsent(up, k -> dirs(r, k)).contains(name) || file && ls(r, up, true).contains(name);
	}

	private String url(Repository r, String path) {
		// 结尾的 @ 防止路径里的 @ 被当成版本号
		return "file://" + encode(dir(r).getPath() + path) + "@";
	}

	/** 中文和特殊字符转成地址里能用的形式 */
	public static String encode(String path) {
		StringBuilder sb = new StringBuilder();
		for (byte b : path.getBytes(StandardCharsets.UTF_8)) {
			char c = (char) (b & 0xff);
			if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || "/-_.~".indexOf(c) >= 0) {
				sb.append(c);
			} else {
				sb.append(String.format("%%%02X", b & 0xff));
			}
		}
		return sb.toString();
	}

	private Element xml(String... args) {
		Cmd c = Cmd.run(30, args);
		if (!c.ok()) {
			throw new ApiException("读取仓库失败：" + c.out.trim());
		}
		try {
			DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
			f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			return f.newDocumentBuilder().parse(new ByteArrayInputStream(c.out.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
		} catch (Exception e) {
			throw new ApiException("读取仓库失败");
		}
	}

	private static String text(Element e, String tag) {
		NodeList n = e.getElementsByTagName(tag);
		return n.getLength() == 0 ? "" : n.item(0).getTextContent();
	}

	/** 下一级目录名，按名称排序 */
	public List<String> dirs(Repository r, String path) {
		return ls(r, path, false);
	}

	private List<String> ls(Repository r, String path, boolean file) {
		List<String> res = new ArrayList<>();
		NodeList n = xml("svn", "ls", "--xml", "--non-interactive", url(r, path)).getElementsByTagName("entry");
		for (int i = 0; i < n.getLength(); i++) {
			Element e = (Element) n.item(i);
			if (file || "dir".equals(e.getAttribute("kind"))) {
				res.add(text(e, "name"));
			}
		}
		res.sort(String::compareTo);
		return res;
	}

	public long youngest(Repository r) {
		Cmd c = Cmd.run(10, "svnlook", "youngest", dir(r).getPath());
		try {
			return c.ok() ? Long.parseLong(c.out.trim()) : -1;
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	public List<Map<String, Object>> log(Repository r, int limit) {
		List<Map<String, Object>> res = new ArrayList<>();
		NodeList n = xml("svn", "log", "--xml", "-v", "--non-interactive", "-l", String.valueOf(limit), url(r, "")).getElementsByTagName("logentry");
		for (int i = 0; i < n.getLength(); i++) {
			Element e = (Element) n.item(i);
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("rev", e.getAttribute("revision"));
			m.put("author", text(e, "author"));
			m.put("date", text(e, "date"));
			m.put("msg", text(e, "msg"));
			NodeList ps = e.getElementsByTagName("path");
			m.put("count", ps.getLength());
			List<String> top = new ArrayList<>();
			for (int k = 0; k < Math.min(3, ps.getLength()); k++) {
				top.add(((Element) ps.item(k)).getAttribute("action") + " " + ps.item(k).getTextContent());
			}
			m.put("paths", top);
			res.add(m);
		}
		return res;
	}
}
