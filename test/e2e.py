#!/usr/bin/env python3
"""端到端测试：启动真实程序和 svnserve，验证接口、安全和目录权限。需要 java、svn。
用法：python3 test/e2e.py target/svnWebUI-*.jar"""
import http.cookiejar, json, os, pathlib, random, re, shutil, socket, subprocess, sys, tempfile, time, urllib.error, urllib.request
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import quote
JAR = pathlib.Path(sys.argv[1]).resolve(); JAVA = os.path.join(os.environ['JAVA_HOME'], 'bin/java') if os.environ.get('JAVA_HOME') else 'java'
W = pathlib.Path(tempfile.mkdtemp(prefix='svnwebui.', dir='/tmp')); H = W/'home'; bad = n = 0; procs = []
def ok(name, c, info=''):
    global bad, n; n += 1; bad += not c
    if not c or os.environ.get('V'): print('通过' if c else '失败', name, '' if c else info, flush=True)
def port(): s = socket.socket(); s.bind(('127.0.0.1', 0)); p = s.getsockname()[1]; s.close(); return p
P, S = port(), port()
class Api:
    def __init__(s): s.o = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def __call__(s, path, body=None, head=True, ip=None):
        q = urllib.request.Request(f'http://127.0.0.1:{P}/api/{path}', None if body is None else json.dumps(body).encode(), {'Content-Type': 'application/json', **({'X-Requested-With': 'svnwebui'} if head else {}), **({'X-Real-IP': ip} if ip else {})})
        try:
            with s.o.open(q, timeout=60) as r: return r.status, json.loads(r.read() or b'null')
        except urllib.error.HTTPError as e:
            t = e.read().decode()
            try: return e.code, json.loads(t)
            except ValueError: return e.code, {'err': t}
def sh(*a): return subprocess.run(a, capture_output=True, text=True, timeout=60)
def svn(u, pw, *a, p=None): return sh('svn', *a, '--non-interactive', '--no-auth-cache', '--config-dir', str(W/'cfg'), '--username', u, '--password', pw)
U = lambda repo, d='', p=None: f'svn://127.0.0.1:{p or S}/{repo}' + quote(d if d != '/' else '') + ('@' if '@' in d else '')
def start(*opt):
    procs.append(subprocess.Popen([JAVA, '-Dfile.encoding=UTF-8', '-Xmx256m', '-jar', str(JAR), f'--server.port={P}', f'--project.home={H}', f'--svn.port={S}', f'--backup.dir={W}/bak', *opt], stdout=open(W/'app.log', 'a'), stderr=subprocess.STDOUT, start_new_session=True))
    for _ in range(120):
        try: Api()('boot'); return
        except Exception: time.sleep(.25)
    print(open(W/'app.log').read()[-3000:]); raise SystemExit('程序没有启动')
def stop(): p = procs.pop(); p.terminate(); p.wait(20)
def access(u, pw, repo, d):
    """实际权限：能列目录算读，能建目录算写"""
    t = f'{d.rstrip("/")}/t{random.getrandbits(48)}'
    if svn(u, pw, 'ls', U(repo, d)).returncode: return 'no'
    return 'rw' if svn(u, pw, 'mkdir', U(repo, t), '-m', 't').returncode == 0 else 'r'
try:
    other = port(); (W/'other').mkdir(); procs.insert(0, subprocess.Popen(['svnserve', '-d', '--foreground', '-r', str(W/'other'), '--listen-host', '127.0.0.1', '--listen-port', str(other)]))
    start(); a = Api()
    c, j = a('boot'); ok('首次使用需要初始化', j['setup'] and not j.get('user'), j); ok('初始化口令不会从接口泄露', 'token' not in json.dumps(j).lower().replace('setup-token.txt', ''))
    adm = {'name': 'boss', 'trueName': '管理员', 'pass': 'Str0ng-Pass-01'}
    ok('口令不对不能初始化', a('setup', {**adm, 'token': 'x'})[0] == 400); tk = (H/'setup-token.txt').read_text().strip()
    ok('弱密码不能初始化', a('setup', {**adm, 'pass': 'boss123456', 'token': tk})[0] == 400); c, j = a('setup', {**adm, 'token': tk}); ok('初始化成功', c == 200, j); ok('不能重复初始化', Api()('setup', {**adm, 'token': tk})[0] == 400)
    ok('数据库只有属主能读写', (H/'sqlite.db').stat().st_mode & 0o77 == 0); ok('口令文件已删除', not (H/'setup-token.txt').exists()); ok('没登录被拒', Api()('users')[0] == 401); ok('缺少跨站请求头被拒', a('repos/create', {'name': 'x'}, head=False)[0] == 403)
    code = lambda x: sh('curl', '-s', '-o', '/dev/null', '-w', '%{http_code}', '--path-as-is', f'http://127.0.0.1:{P}{x}').stdout
    ok('旧页面已关闭', all(code(x) == '404' for x in ('/adminPage/login', '/adminPage/user/detail?id=1', '/adminPage/user/.js', '//adminPage/user', '/adminpage/config', '/%61dminPage/user')))
    ok('首页能打开', 'html' in sh('curl', '-s', f'http://127.0.0.1:{P}/').stdout.lower()); ok('启动没有影响别的 svnserve', procs[0].poll() is None)
    # 角色、人员、仓库
    R = {x: a('roles/save', {'name': x})[1]['id'] for x in ('技术', '商务')}; ok('同名角色被拒', a('roles/save', {'name': '技术'})[0] == 400)
    c, j = a('users/create', {'roleId': R['技术'], 'items': [{'name': f'u{i}', 'trueName': f'用户{i}'} for i in range(5)]}); PW = {x['name']: x['pass'] for x in j}; ok('批量建账号', c == 200 and len(PW) == 5, j)
    ok('密码足够强且互不相同', len(set(PW.values())) == 5 and all(len(x) == 12 for x in PW.values()))
    for x in ('u0', 'a b', 'x\n[/]', '@g', 'svnWebUI', '-rf', ''): ok(f'非法或重复账号被拒 {x!r}', a('users/create', {'items': [{'name': x}]})[0] == 400)
    ok('批量里有一个不对就全不建', a('users/create', {'items': [{'name': 'good1'}, {'name': 'u0'}]})[0] == 400 and 'good1' not in str(a('users')[1]))
    c, j = a('users'); ID = {x['name']: x['id'] for x in j['users']}; ok('人员列表里没有密码', not any(p in json.dumps(j) for p in [*PW.values(), adm['pass']]) and 'pass' not in json.dumps(j))
    ok('非法仓库名被拒', all(a('repos/create', {'name': x})[0] == 400 for x in ('', '../x', 'a b', 'a;b', '-x', 'a:b')))
    c, j = a('repos/create', {'name': 'docs'}); RID = j.get('id'); ok('新建仓库', c == 200, j); ok('重复仓库被拒', a('repos/create', {'name': 'docs'})[0] == 400)
    DS = ['/01_研发', '/01_研发/01_客户 甲', '/01_研发/01_客户 甲/01_需求', '/02_测试', '/02_测试/A&B@公司', '/94_限权']; r = sh('svnmucc', '-m', 'i', '-U', f'file://{H}/repo/docs', *[y for d in DS for y in ('mkdir', d[1:].replace('@', '%40'))]); ok('建测试目录', r.returncode == 0, r.stderr)
    ok('读目录', a(f'dirs?repoId={RID}')[1] == ['01_研发', '02_测试', '94_限权'] and a(f'dirs?repoId={RID}&path=' + quote('/02_测试'))[1] == ['A&B@公司'], a(f'dirs?repoId={RID}')); ok('目录越界被拒', a(f'dirs?repoId={RID}&path=/../..')[0] == 400)
    ok('默认没人能访问', access('u0', PW['u0'], 'docs', '/') == 'no')
    def save(cs, ver=None): return a('perm/save', {'repoId': RID, 'ver': ver or a(f'perm?repoId={RID}')[1]['ver'], 'changes': cs})
    c, j = save([{'type': 'role', 'id': R['技术'], 'path': '/', 'level': 'rw'}, {'type': 'role', 'id': R['技术'], 'path': '/94_限权', 'level': 'no'}, {'type': 'user', 'id': ID['u1'], 'path': '/94_限权', 'level': 'rw'}, {'type': 'user', 'id': ID['u2'], 'path': '/02_测试', 'level': 'no'}]); ok('保存权限', c == 200, j)
    for u, d, w in (('u0', '/01_研发', 'rw'), ('u0', '/94_限权', 'no'), ('u1', '/94_限权', 'rw'), ('u2', '/02_测试', 'no'), ('u2', '/02_测试/A&B@公司', 'no'), ('u2', '/01_研发', 'rw')): g = access(u, PW[u], 'docs', d); ok(f'{u} {d} 应为 {w}', g == w, g)
    ok('旧版本号保存被拒', save([{'type': 'user', 'id': ID['u1'], 'path': '/', 'level': 'r'}], ver='0')[0] == 409)
    for x in ({'path': '/a]\n[docs:/'}, {'path': 'abc'}, {'path': '/../x'}, {'level': 'rwx'}, {'type': 'group'}, {'id': 'nobody'}): ok(f'非法权限数据被拒 {x}', save([{'type': 'user', 'id': ID['u1'], 'path': '/', 'level': 'r', **x}])[0] == 400)
    r = svn('u0', PW['u0'], 'checkout', '-q', U('docs'), str(W/'wc')); ok('整库拉取不含看不到的目录', r.returncode == 0 and (W/'wc/01_研发').is_dir() and not (W/'wc/94_限权').exists(), r.stderr)
    ok('匿名访问被拒', sh('svn', 'ls', '--non-interactive', '--no-auth-cache', '--config-dir', str(W/'cfg2'), U('docs')).returncode != 0)
    # 随机组合：独立实现一遍规则，和 svnserve 的实际结果比
    rnd = random.Random(int(os.environ.get('SEED', '7'))); us = [f'u{i}' for i in range(5)]
    for u in us[3:]: a('users/save', {'id': ID[u], 'trueName': u, 'roleId': R['商务'], 'admin': False})
    role = {u: R['商务'] if u in us[3:] else R['技术'] for u in us}
    for rd in range(3):
        cur = a(f'perm?repoId={RID}')[1]; cs = [{'type': x['type'], 'id': x['id'], 'path': x['path']} for x in cur['rows']]; M = {}
        for t, i in [('user', ID[u]) for u in us] + [('role', x) for x in R.values()]:
            for d in ['/'] + DS:
                if rnd.random() < (.3 if t == 'user' else .45): M[t, i, d] = rnd.choice(['rw', 'r', 'no'])
        cs = [x for x in cs if (x['type'], x['id'], x['path']) not in M] + [{'type': t, 'id': i, 'path': d, 'level': l} for (t, i, d), l in M.items()]; c, j = save(cs); ok('保存随机权限', c == 200, j)
        def want(u, d):
            while True:
                for k in (('user', ID[u], d), ('role', role[u], d)):
                    if k in M: return M[k]
                if d == '/': return 'no'
                d = d.rsplit('/', 1)[0] or '/'
        T = [(u, d) for u in us for d in ['/'] + DS]
        with ThreadPoolExecutor(8) as ex: G = list(ex.map(lambda x: access(x[0], PW[x[0]], 'docs', x[1]), T))
        # 并发建目录偶尔会撞版本，写权限不符时单独重试一次
        df = [(u, d, want(u, d), g) for (u, d), g in zip(T, G) if g != want(u, d) and access(u, PW[u], 'docs', d) != want(u, d)]; ok(f'随机权限第 {rd + 1} 轮 {len(T)} 组全部一致', not df, df[:4])
    # 只读、停用、重设密码
    save([{'type': 'user', 'id': ID['u0'], 'path': d, 'level': 'rw' if d == '/' else None} for d in ['/'] + DS] + [{'type': 'role', 'id': R['技术'], 'path': d} for d in DS]); ok('恢复可改', access('u0', PW['u0'], 'docs', '/01_研发') == 'rw')
    ok('仓库设只读', a('repos/save', {'id': RID, 'mark': '说明', 'enable': True, 'readOnly': True})[0] == 200 and access('u0', PW['u0'], 'docs', '/01_研发') == 'r'); a('repos/save', {'id': RID, 'mark': '', 'enable': False, 'readOnly': False}); ok('仓库停用', access('u0', PW['u0'], 'docs', '/') == 'no'); a('repos/save', {'id': RID, 'mark': '', 'enable': True, 'readOnly': False}); ok('仓库恢复', access('u0', PW['u0'], 'docs', '/') == 'rw')
    b = Api(); ok('普通用户能登录页面', b('login', {'name': 'u0', 'pass': PW['u0']})[0] == 200); ok('普通用户不能管理', b('users')[0] == 403 and b('users/reset', {'ids': [ID['u1']]})[0] == 403); c, j = b('me'); ok('能看到自己的仓库', j['repos'][0]['name'] == 'docs' and j['repos'][0]['level'] == 'rw', j)
    ok('改密码要验证原密码', b('me/password', {'old': 'x', 'pass': 'New-Passw0rd!'})[0] == 400); ok('改密码不能太弱', b('me/password', {'old': PW['u0'], 'pass': 'u0'})[0] == 400); ok('改密码', b('me/password', {'old': PW['u0'], 'pass': 'New-Passw0rd!'})[0] == 200); ok('新密码能用、旧密码失效', access('u0', 'New-Passw0rd!', 'docs', '/') == 'rw' and access('u0', PW['u0'], 'docs', '/') == 'no'); PW['u0'] = 'New-Passw0rd!'
    c, j = a('users/reset', {'ids': [ID['u0'], ID['u1']]}); ok('重设密码', c == 200 and len(j) == 2); ok('重设后页面登录也失效', b('me')[0] == 401); PW.update({x['name']: x['pass'] for x in j}); ok('重设后 SVN 可用', access('u0', PW['u0'], 'docs', '/') == 'rw')
    ok('在用账号不能删', a('users/delete', {'id': ID['u0']})[0] == 400); a('users/state', {'id': ID['u0'], 'active': False}); ok('停用后不能登录', access('u0', PW['u0'], 'docs', '/') == 'no' and Api()('login', {'name': 'u0', 'pass': PW['u0']})[0] == 400)
    c, j = a('users/state', {'id': ID['u0'], 'active': True}); ok('重新启用发新密码', j and j[0]['pass'] != PW['u0'] and access('u0', j[0]['pass'], 'docs', '/') == 'rw'); ok('最后一个管理员不能停用或降级', a('users/state', {'id': ID['boss'], 'active': False})[0] == 400 and a('users/save', {'id': ID['boss'], 'trueName': '', 'roleId': '', 'admin': False})[0] == 400)
    ok('负责人登记', a('owners/save', {'repoId': RID, 'path': DS[1], 'owner': ID['u1'], 'members': [ID['u2']], 'status': 'doing'})[0] == 200); it = [x for t in a(f'owners?repoId={RID}')[1]['tops'] for x in t['items'] if x['path'] == DS[1]]; ok('负责人读回', it and it[0]['owner'] == ID['u1'] and it[0]['members'] == [ID['u2']], it)
    save([{'type': 'user', 'id': ID['u2'], 'path': DS[1], 'level': 'r'}]); m = Api(); m('login', {'name': 'u2', 'pass': PW['u2']}); pj = m('me')[1]['projects']; ok('我的项目只列真实存在的', len(pj) == 1 and pj[0]['level'] == 'r' and not pj[0]['owner'], pj); ok('我的项目地址能直接用', svn('u2', PW['u2'], 'ls', pj[0]['url'] + '@').returncode == 0, pj)
    save([{'type': 'user', 'id': ID['u2'], 'path': DS[1], 'level': 'no'}]); ok('没权限的项目不列出', m('me')[1]['projects'] == [])
    a('users/state', {'id': ID['u1'], 'active': False}); ok('删除停用账号', a('users/delete', {'id': ID['u1']})[0] == 200); it = [x for t in a(f'owners?repoId={RID}')[1]['tops'] for x in t['items'] if x['path'] == DS[1]]; ok('删除后负责人一并清掉', it[0]['owner'] == '', it); ok('有人用的角色不能删', a('roles/delete', {'id': R['技术']})[0] == 400)
    # 仓库保留名、默认权限、只改提交的字段
    ok('保留名不能当仓库名', all(a('repos/create', {'name': x})[0] == 400 for x in ('passwd', 'authz', 'authz.tmp', 'Passwd.TMP')))
    a('repos/save', {'id': RID, 'mark': '甲改说明'}); a('repos/save', {'id': RID, 'all': 'r'}); q = [x for x in a('repos')[1] if x['id'] == RID][0]; ok('只改提交的字段', q['mark'] == '甲改说明' and q['all'] == 'r' and q['enable'] and not q['readOnly'], q)
    c, j = a('users/create', {'items': [{'name': 'norole'}]}); nr = j[0]['pass']; ok('默认权限对没角色的人生效', access('norole', nr, 'docs', '/') == 'r'); a('repos/save', {'id': RID, 'all': 'no'}); ok('默认改回看不到', access('norole', nr, 'docs', '/') == 'no')
    ok('不存在的目录不能登记负责人', a('owners/save', {'repoId': RID, 'path': '/没有/这个', 'owner': '', 'members': [], 'status': ''})[0] == 400)
    # 数据库写失败：整批撤销，已生效的权限不受影响；恢复后能继续用
    import sqlite3; dbf = str(H/'sqlite.db'); before = (H/'repo/authz').read_text(); n0 = len(a('users')[1]['users']); v0 = a(f'perm?repoId={RID}')[1]
    x = sqlite3.connect(dbf); x.execute("create trigger boom before insert on op_log when new.content like '%炸%' begin select raise(abort, '模拟磁盘写满'); end"); x.commit(); x.close()
    c, j = a('users/create', {'items': [{'name': 'okone', 'trueName': '甲'}, {'name': 'boomer', 'trueName': '炸'}]}); ok('写库中途失败会报错', c == 500, j); ok('整批撤销，没有建出半批账号', len(a('users')[1]['users']) == n0); ok('失败后权限文件原样', (H/'repo/authz').read_text() == before and 'okone' not in (H/'repo/passwd').read_text())
    x = sqlite3.connect(dbf); x.execute('drop trigger boom'); x.execute('alter table repository_user rename to ru_x'); x.commit(); x.close(); c, j = a('users/create', {'items': [{'name': 'later'}]}); ok('读不到权限表时不会清空权限', c == 500 and (H/'repo/authz').read_text() == before, j)
    x = sqlite3.connect(dbf); x.execute('alter table ru_x rename to repository_user'); x.commit(); x.close(); ok('恢复后正常', access('u2', PW['u2'], 'docs', '/') != 'no' and a('users/create', {'items': [{'name': 'later'}]})[0] == 200)
    # 旧数据：角色有上级角色、同一目录重复授权、名字会破坏配置格式
    x = sqlite3.connect(dbf); x.execute('insert into group_group(id,master_group_id,slave_group_id) values(?,?,?)', ('9001', R['商务'], R['技术'])); [x.execute('insert into repository_group(id,repository_id,group_id,path,permission) values(?,?,?,?,?)', (str(9100 + i), RID, R['商务'], q, l)) for i, (q, l) in enumerate([('/94_限权', 'r'), ('/94_限权/', 'rw')])]; x.execute("insert into user(id,name,pass,type,open) values('9200','bad]\n[docs:/]\n* = rw','x',0,0)"); x.commit(); x.close()
    a('repos/save', {'id': RID, 'mark': ''}); us = a('users')[1]['users']; ok('上级角色会算进来', set([R['商务'], R['技术']]) <= set(next(z for z in us if z['name'] == 'u2')['all'])); pr = [z for z in a(f'perm?repoId={RID}')[1]['rows'] if z['id'] == R['商务'] and z['path'] == '/94_限权']; ok('重复授权合并成一条', len(pr) == 1 and pr[0]['level'] == 'rw', pr); ok('有下级的角色不能删', a('roles/delete', {'id': R['商务']})[0] == 400)
    ok('异常账号名被跳过，不影响别人', '* = rw' not in (H/'repo/authz').read_text() and access('u2', PW['u2'], 'docs', '/') != 'no')
    x = sqlite3.connect(dbf); [x.execute(f"delete from {t} where id like '9%' and length(id)=4") for t in ('group_group', 'repository_group', 'user')]; x.commit(); x.close(); a('repos/save', {'id': RID, 'mark': ''})
    # 改默认权限后，别人手里的旧页面不能直接保存；禁止登录的管理员改名后仍不能登录；单个文件的权限不算失效
    v = a(f'perm?repoId={RID}')[1]['ver']; a('repos/save', {'id': RID, 'all': 'r'}); ok('默认权限变了要重新确认', a('perm/save', {'repoId': RID, 'ver': v, 'changes': [{'type': 'user', 'id': ID['u2'], 'path': '/', 'level': None}]})[0] == 409); a('repos/save', {'id': RID, 'all': 'no'})
    x = sqlite3.connect(dbf); x.execute("update user set type=1, allow_login=0 where name='u3'"); x.commit(); x.close(); u3 = next(z for z in a('users')[1]['users'] if z['name'] == 'u3'); a('users/save', {'id': ID['u3'], 'trueName': '改名', 'roleId': u3['roles'][0], 'admin': True}); ok('禁止登录的管理员改名后仍不能登录', Api()('login', {'name': 'u3', 'pass': PW['u3']})[0] == 400); ok('不能只剩禁止登录的管理员', a('users/state', {'id': ID['boss'], 'active': False})[0] == 400); a('users/save', {'id': ID['u3'], 'trueName': '用户3', 'roleId': u3['roles'][0], 'admin': False})
    (W/'f').write_text('x'); sh('svnmucc', '-m', 'f', '-U', f'file://{H}/repo/docs', 'put', str(W/'f'), '02_测试/工资.txt'); save([{'type': 'user', 'id': ID['u2'], 'path': '/02_测试/工资.txt', 'level': 'no'}]); ok('文件上的权限不算失效', a(f'perm?repoId={RID}')[1]['gone'] == [] and svn('u2', PW['u2'], 'cat', U('docs', '/02_测试/工资.txt')).returncode != 0)
    # 目录改名后能发现失效的权限
    save([{'type': 'user', 'id': ID['u2'], 'path': '/02_测试', 'level': 'r'}]); sh('svn', 'mv', '-m', 'mv', f'file://{H}/repo/docs/' + quote('02_测试'), f'file://{H}/repo/docs/' + quote('02_测试改名')); ok('发现失效目录', '/02_测试' in a(f'perm?repoId={RID}')[1]['gone']); sh('svn', 'mv', '-m', 'mv', f'file://{H}/repo/docs/' + quote('02_测试改名'), f'file://{H}/repo/docs/' + quote('02_测试')); ok('改回来就正常', a(f'perm?repoId={RID}')[1]['gone'] == [])
    # 备份：能恢复、可重复、文件只有属主能读；svnserve 被杀掉后自动拉起
    def bak():
        a('service/backup', {})
        for _ in range(100):
            j = a('service')[1]['backup']
            if not j['running']: return j
            time.sleep(.1)
    j = bak(); ok('备份成功', j and j['ok'] and not j['error'], j); y = lambda p: sh('svnlook', 'youngest', str(p)).stdout.strip(); ok('备份版本一致且完整', y(W/'bak/repo/docs') == y(H/'repo/docs') != '' and sh('svnadmin', 'verify', '-q', str(W/'bak/repo/docs')).returncode == 0)
    f = list((W/'bak/db').glob('sqlite-*.db')); ok('账号库备份只有属主能读', len(f) == 1 and f[0].stat().st_mode & 0o77 == 0 and (W/'bak/db').stat().st_mode & 0o77 == 0, f); import sqlite3; ok('账号库备份能打开', sqlite3.connect(f[0]).execute('select count(*) from user').fetchone()[0] >= 5)
    u, pw = 'u2', PW['u2']; r0 = y(H/'repo/docs'); sh('svnmucc', '-m', 'b', '-U', f'file://{H}/repo/docs', 'mkdir', '备份后新增'); j = bak(); ok('第二次增量备份', not j['error'] and int(y(W/'bak/repo/docs')) == int(r0) + 1, j)
    shutil.move(H/'repo/docs', W/'moved'); j = bak(); ok('仓库文件不见了，备份要报错', '不见了' in (j['error'] or ''), j); shutil.move(W/'moved', H/'repo/docs'); ok('放回来后备份恢复正常', not bak()['error'])
    os.kill(int((H/'svnserve.pid').read_text()), 9)
    # 登记已有仓库、移除不删文件
    sh('svnadmin', 'create', str(H/'repo/old1')); CF = (H/'repo/old1/conf/svnserve.conf').read_bytes(); ok('没登记的仓库谁都进不去', all(access(u, PW.get(u, 'x'), 'old1', '/') == 'no' for u in ('u2', 'nobody')) and sh('svn', 'ls', '--non-interactive', U('old1')).returncode != 0); (H/'repo/halfrepo/db').mkdir(parents=True); (H/'repo/坏名字/db').mkdir(parents=True); q = a('repos/scan', {})[1]; ok('扫描已有仓库，不完整的不收', q['added'] == ['old1'] and len(q['bad']) == 2, q); o = [x for x in a('repos')[1] if x['name'] == 'old1'][0]; ok('移除要输对名字', a('repos/remove', {'id': o['id'], 'confirm': 'x'})[0] == 400); ok('移除后文件还在', a('repos/remove', {'id': o['id'], 'confirm': 'old1'})[0] == 200 and (H/'repo/old1/db').is_dir()); ok('不改动仓库自带的配置', CF == (H/'repo/old1/conf/svnserve.conf').read_bytes()); [shutil.rmtree(H/'repo'/x) for x in ('halfrepo', '坏名字')]
    c, j = a('logs'); ok('有操作记录且不含密码', j['total'] > 20 and not any(p in json.dumps(j) for p in PW.values()), j.get('total')); c, j = a(f'commits?repoId={RID}&limit=5'); ok('提交记录', c == 200 and len(j) == 5 and j[0]['author'], j)
    m = {f: oct((H/f).stat().st_mode & 0o777) for f in ('repo/passwd', 'repo/authz')}; ok('密码文件只有属主能读', set(m.values()) == {'0o600'}, m)
    # 换端口、端口冲突、重启后数据仍在
    for _ in range(80):
        if a('service')[1]['running']: break
        time.sleep(.2)
    ok('svnserve 意外退出后自动拉起', access('u2', PW['u2'], 'docs', '/02_测试') != 'no' and procs[0].poll() is None)
    np = port(); c, j = a('service/save', {'port': str(np), 'host': ''}); ok('换端口', c == 200 and j['running'] and svn('u2', PW['u2'], 'info', U('docs', '', np)).returncode in (0, 1), j); ok('旧端口已关闭', socket.socket().connect_ex(('127.0.0.1', S)) != 0)
    c, j = a('service/save', {'port': str(P), 'host': ''}); ok('端口被占用时恢复原端口', c == 400 and a('service')[1]['running'] and a('service')[1]['port'] == str(np), j); S = np
    stop(); start(); a = Api(); ok('重启后能登录', a('login', {'name': 'boss', 'pass': adm['pass']})[0] == 200); ok('重启后服务和仓库正常', a('service')[1]['running'] and len(a('repos')[1]) == 1); ok('重启没有影响别的 svnserve', procs[0].poll() is None)
    x = Api(); [x('login', {'name': 'boss', 'pass': 'bad'}) for _ in range(8)]; ok('连续输错被锁定', x('login', {'name': 'boss', 'pass': adm['pass']})[0] == 429)
    good = {'name': 'boss', 'pass': adm['pass']}; ok('没配置代理时，伪造来源 IP 绕不过锁定', x('login', good, ip='203.0.113.9')[0] == 429)
    stop(); start('--proxy.ipHeader=X-Real-IP'); [x('login', {**good, 'pass': 'bad'}, ip='203.0.113.1') for _ in range(8)]
    ok('配置代理后按真实来源 IP 限速', x('login', good, ip='203.0.113.1')[0] == 429 and x('login', good, ip='203.0.113.2')[0] == 200)
finally:
    for p in procs: p.terminate(); p.wait(20)
    f = H/'svnserve.pid'
    if f.exists(): sh('kill', f.read_text().strip())
    lg = (W/'app.log').read_text() if (W/'app.log').exists() else ''; er = [l for l in lg.splitlines() if 'ERROR' in l or 'Exception' in l]
    if er: print('程序日志里的错误：', *er[:8], sep='\n  ')
    if not os.environ.get('KEEP'): shutil.rmtree(W, ignore_errors=True)
print(f'共 {n} 项，失败 {bad} 项'); sys.exit(bool(bad))
