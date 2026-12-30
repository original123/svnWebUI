package com.cym.sqlhelper.utils;

import java.io.Reader;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.concurrent.Callable;

import org.noear.solon.annotation.Component;
import org.noear.solon.annotation.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.cym.sqlhelper.config.DataSourceEmbed;

import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Db;
import cn.hutool.db.Entity;
import cn.hutool.db.handler.EntityListHandler;
import cn.hutool.db.sql.SqlExecutor;

@Component
public class JdbcTemplate {
	@Inject
	DataSourceEmbed dataSourceEmbed; 
	static Logger logger = LoggerFactory.getLogger(JdbcTemplate.class);
	/** 当前线程正在进行的事务 */
	private final ThreadLocal<Connection> tx = new ThreadLocal<>();
	private final ThreadLocal<Runnable> after = new ThreadLocal<>();

	/** 事务里：等提交成功后再执行（只保留最后一次）；不在事务里：立即执行 */
	public void afterCommit(Runnable r) {
		if (tx.get() == null) {
			r.run();
		} else {
			after.set(r);
		}
	}

	/** 里面的读写要么全部生效，要么全部撤销 */
	public <T> T transaction(Callable<T> work) throws Exception {
		if (tx.get() != null) {
			return work.call();
		}
		T res;
		Runnable r;
		try (Connection c = dataSourceEmbed.getDataSource().getConnection()) {
			c.setAutoCommit(false);
			tx.set(c);
			try {
				res = work.call();
				c.commit();
				r = after.get();
			} catch (Throwable e) {
				c.rollback();
				throw e;
			} finally {
				tx.remove();
				after.remove();
				c.setAutoCommit(true);
			}
		}
		if (r != null) {
			r.run();
		}
		return res;
	}
	
	public List<Map<String, Object>> queryForList(String formatSql, Object... array) {
		try {
			Connection c = tx.get();
			List<Entity> list = c == null ? Db.use(dataSourceEmbed.getDataSource()).query(formatSql, array) : SqlExecutor.query(c, formatSql, new EntityListHandler(), array);

			List<Map<String, Object>> mapList = new ArrayList<>();
			for (Entity entity : list) {
				Map<String, Object> map = new HashMap<>();
				for (Map.Entry entry : entity.entrySet()) {
					map.put(entry.getKey().toString(), entry.getValue());
				}
				mapList.add(map);
			}

			return mapList;
		} catch (SQLException e) {
			// 不能返回空结果：否则会被当成“没有数据”，进而生成没有人的权限文件
			throw new IllegalStateException("读数据库失败：" + e.getMessage(), e);
		}
	}

//	public String clobToStr(JdbcClob jdbcClob) {
//		try {
//			StringBuilder builder = new StringBuilder();
//			Reader rd = jdbcClob.getCharacterStream();
//			char[] str = new char[1];
//			while (rd.read(str) != -1) {
//				builder.append(new String(str));
//			}
//			return builder.toString();
//		} catch (Exception e) {
//			logger.error(e.getMessage(), e);
//		}
//
//		return null;
//	}

	public Set<String> queryForColumn(Class clazz) throws SQLException {
		Set<String> set = new HashSet<>();
		String sql = "select * from `" + StrUtil.toUnderlineCase(clazz.getSimpleName()) + "` where 1=0";
		try (Connection c = dataSourceEmbed.getDataSource().getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
			for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) {
				set.add(rs.getMetaData().getColumnName(i).toLowerCase());
			}
		}

		return set;
	}

	public Long queryForCount(String formatSql, Object... array) {
		List<Map<String, Object>> list = queryForList(formatSql, array);
		if (list != null && list.size() != 0) {
			Map<String, Object> map = list.get(0);
			for (Entry<String, Object> entity : map.entrySet()) {
				if (entity.getValue() instanceof Long) {
					return (Long) entity.getValue();
				}
				if (entity.getValue() instanceof Integer) {
					return ((Integer) entity.getValue()).longValue();
				}
				if (entity.getValue() instanceof Short) {
					return ((Short) entity.getValue()).longValue();
				}
			}
		}

		return 0l;
	}

	public void execute(String formatSql, Object... array) {
		try {
			Connection c = tx.get();
			if (c == null) {
				Db.use(dataSourceEmbed.getDataSource()).execute(formatSql, array);
			} else {
				SqlExecutor.execute(c, formatSql, array);
			}
		} catch (SQLException e) {
			throw new IllegalStateException("写数据库失败：" + e.getMessage(), e);
		}

	}

}
