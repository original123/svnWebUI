# svnWebUI（新界面版）

用网页管理 SVN：建账号、按目录设权限、登记项目负责人、自动备份。适合用 SVN 存文档和资料的团队，管理员不用再手写配置文件。

本项目基于 [cym1102/svnWebUI](https://github.com/cym1102/svnWebUI) 1.9.4 改造，感谢原作者。

![目录权限](README/ui/目录权限.png)

## 主要功能

- **目录权限**：一张表看清“谁能看、谁能改”。先给角色设好，个别人不一样再单独改。
- **三种权限**：可改、只看、看不到。越靠近目标目录的设置越优先；同一个目录上，个人设置优先于角色。
- **谁能访问**：点一个目录，列出能改、只看和看不到它的人。
- **人员**：批量建账号，自动生成随机密码，密码只显示一次；停用后立即失效。
- **项目负责人**：每个项目登记负责人和参与人，只做登记，不影响权限。
- **我的 SVN**：普通用户登录后只看到自己的项目和地址，复制后只检出那一个文件夹，不用拉整个仓库。
- **备份**：每天自动备份仓库和数据库，也可以随时手动备份。
- **记录**：谁在什么时候改了什么权限，以及仓库的提交记录。

| 给一个人单独设权限 | 查谁能访问 | 普通用户看到的页面 |
|---|---|---|
| ![单独设置](README/ui/单独设置.png) | ![谁能访问](README/ui/谁能访问.png) | ![我的 SVN](README/ui/我的SVN.png) |

## 用 Docker 安装（推荐）

需要 Docker 和 Docker Compose。镜像在本机构建，没有发布到公共仓库。

```
git clone https://github.com/original123/svnWebUI.git
cd svnWebUI
docker compose up -d --build
```

1. 打开 `http://服务器IP:6060`。
2. 第一次要输入初始化口令，用这条命令查看：

   ```
   docker compose exec svnwebui cat /home/svnWebUI/setup-token.txt
   ```

3. 创建管理员，然后新建仓库、角色和账号。
4. 用任意 SVN 客户端检出 `svn://服务器IP:3690/仓库名`。

说明：

- 容器不需要 root，也不需要 `--privileged`。
- 数据在 `data` 卷，备份在 `backup` 卷。想放到服务器目录，按 `docker-compose.yml` 里的注释改，备份最好放另一块盘。
- 换 SVN 端口时，`--svn.port` 和端口映射要一起改，否则页面上显示的地址不能直接用。
- 连不上 Docker Hub 时，可以用构建参数 `NODE_IMAGE`、`MAVEN_IMAGE`、`RUNTIME_IMAGE`、`APT_MIRROR` 换成能访问的地址。

## 开启 HTTPS

页面会传输登录密码，只要不是纯内网使用，就建议开启。

1. 准备证书，放到 `docker/certs/server.crt` 和 `docker/certs/server.key`。没有域名时可以自己签一张：

   ```
   docker/make-cert.sh docker/certs 服务器IP
   ```

   容器默认用 uid 1000 运行，要保证它能读这两个文件。

2. 改 `docker-compose.yml`：在 `BOOT_OPTIONS` 末尾加 `--proxy.ipHeader=X-Real-IP`，端口 `6060:6060` 改成 `127.0.0.1:6060:6060`。
3. 启动后打开 `https://服务器IP:8443`：

   ```
   docker compose --profile https up -d
   ```

自己签的证书，浏览器第一次会提示不安全。把 `ca.crt` 装到电脑的受信任根证书里就不再提示。`ca.key` 请离线保存，不要放在服务器上。

`svn://` 不经过 HTTPS：登录密码不会明文传输，但文件内容不加密。对保密要求高时，请通过 VPN 使用。

## 用 jar 运行

需要 Java 8 以上和 Subversion。编译需要 Node 22 和 Maven：

```
cd web && npm ci && npm run build && cd ..
mvn package -DskipTests
java -Dfile.encoding=UTF-8 -jar target/svnWebUI-1.9.4.jar --project.home=/home/svnWebUI/ --backup.dir=/backup
```

| 参数 | 作用 | 默认值 |
|---|---|---|
| `--server.port` | 网页端口 | 6060 |
| `--svn.port` | SVN 端口 | 3690 |
| `--project.home` | 数据目录，存放仓库、数据库和日志 | `/home/svnWebUI/` |
| `--backup.dir` | 备份目录，不填就不自动备份 | 空 |
| `--proxy.ipHeader` | 前面有自己的反向代理时，填它写入真实来源 IP 的请求头 | 空 |
| `--project.legacyPages=true` | 打开原版旧页面 | 关闭 |

没有反向代理时不要填 `--proxy.ipHeader`，否则别人可以伪造来源 IP，绕过登录次数限制。

## 接入已有仓库

把仓库文件夹复制到数据目录的 `repo` 下，确保运行账号能读写，再在“仓库”页点“扫描已有仓库”。没登记的仓库默认谁都进不去。

## 恢复备份

1. 停掉程序。
2. 把备份目录 `repo` 下的仓库复制回数据目录的 `repo`。
3. 把备份目录 `db` 里最新的一份复制成数据目录的 `sqlite.db`。
4. 重新启动。

建议定期在另一台机器上实际恢复一次，确认备份可用。

## 忘记管理员密码

先停掉程序，再加上 `--project.findPass=true` 运行一次，会打印所有账号和密码：

```
java -jar svnWebUI.jar --project.home=/home/svnWebUI/ --project.findPass=true
```

SVN 自带的密码文件要求保存原文，所以数据目录里能查到密码。请保护好数据目录和备份目录的访问权限。

## 开发和测试

```
cd web && npm run dev
python3 -B test/e2e.py target/svnWebUI-1.9.4.jar
node test/ui.mjs target/svnWebUI-1.9.4.jar 截图目录
```

`e2e.py` 会启动真实的程序和 svnserve，检查接口、权限和备份。`ui.mjs` 用本机的 Chrome 检查页面。两个测试都在临时目录里运行，不影响已有数据。

## 许可证与原作者

使用[木兰宽松许可证](LICENSE)，保留原项目的版权声明。

原作者：cym1102，邮箱 cym1102@qq.com，QQ 交流群 1106758598、560797506。
原项目：https://github.com/cym1102/svnWebUI 。下面是原作者的微信捐赠码，欢迎支持：

<img src="README/weixin.png" height="160" width="160">
