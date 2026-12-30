// 界面自动化测试：全新环境启动程序，用真实浏览器走完整流程，并用 svn 核对结果。需要 java、svn、Chrome
// 用法：node test/ui.mjs target/svnWebUI-1.9.4.jar [截图目录]
import { spawn, spawnSync } from 'node:child_process'
import fs from 'node:fs'
import net from 'node:net'
import os from 'node:os'
import path from 'node:path'
import { withPage } from './cdp.mjs'

const jar = path.resolve(process.argv[2]), shots = process.argv[3]
if (shots) fs.mkdirSync(shots, { recursive: true })
const zz = (ms) => new Promise((r) => setTimeout(r, ms))
const port = () => new Promise((r) => { const s = net.createServer().listen(0, '127.0.0.1', () => { const p = s.address().port; s.close(() => r(p)) }) })
const home = fs.mkdtempSync(path.join(os.tmpdir(), 'svnwebui-home-'))
const P = await port(), S = await port(), base = `http://127.0.0.1:${P}`
const java = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin/java') : 'java'
const app = spawn(java, ['-Dfile.encoding=UTF-8', '-Xmx256m', '-jar', jar, `--server.port=${P}`, `--project.home=${home}`, `--svn.port=${S}`, `--backup.dir=${home}/bak`], { stdio: ['ignore', fs.openSync(path.join(home, 'app.log'), 'w'), 'inherit'] })
let n = 0, bad = 0
const ok = (name, c, info = '') => { n++; if (!c) bad++; if (!c || process.env.V) console.log(c ? '通过' : '失败', name, c ? '' : JSON.stringify(info)) }
const svn = (u, pw, ...a) => spawnSync('svn', [...a, '--non-interactive', '--no-auth-cache', '--username', u, '--password', pw], { encoding: 'utf8' })
const url = (d = '') => `svn://127.0.0.1:${S}/docs${encodeURI(d)}`
const TOPS = ['00_新项目模板', '01_研发', '02_测试', '03_产品手册_ABC', '04_质量检查', '05_客户项目', '06_演示系统_Demo', '07_其他项目', '90_公司资料与投标', '91_技术规范与运维', '92_制度与培训', '93_共享基础数据', '94_限权资料']

try {
  let up = false
  for (let i = 0; i < 160 && !up && app.exitCode === null; i++) { try { up = (await fetch(base + '/api/boot')).ok } catch {} if (!up) await zz(250) }
  if (!up) throw new Error('程序没有启动：' + fs.readFileSync(path.join(home, 'app.log'), 'utf8').slice(-1500))
  await withPage(async (p) => {
    let k = 0
    const shot = (name) => shots && p.shot(path.join(shots, `${String(++k).padStart(2, '0')}_${name}.png`))
    const nav = async (t) => { await p.click(t, 'nav button'); await p.zz(350) }
    const text = () => p.ev("return ([...document.querySelectorAll('dialog[open]')].pop()||document.body).innerText")
    const toast = () => p.ev("return document.querySelector('.toast')?.innerText||''")
    const cell = (t) => p.ev(`return [...document.querySelectorAll('.tbl .cell')].find(e=>e.getAttribute('aria-label').startsWith(${JSON.stringify(t)}))?.getAttribute('aria-label')`)
    const ready = () => p.until("return document.querySelectorAll('.tbl .cell').length>14&&!document.querySelector('.tbl.loading')")
    const select = (label, opt) => p.ev(`const e=[...([...document.querySelectorAll('dialog[open]')].pop()||document).querySelectorAll('select')].find(x=>(x.getAttribute('aria-label')||x.closest('label')?.innerText||'').includes(${JSON.stringify(label)}));const o=[...e.options].find(o=>o.text.trim()===${JSON.stringify(opt)});e.value=o.value;e.dispatchEvent(new Event('change',{bubbles:true}));return true`)
    const pick = (t) => p.click(t, '.menu button')
    const login = async (u, pw) => { await p.type('input[autocomplete=username]', u); await p.type('input[type=password]', pw); await p.click('登录', 'button'); await p.zz(500) }

    // 初始化
    await p.goto(base)
    ok('首次打开是初始化页', await p.has('创建管理员'))
    await shot('初始化')
    await p.type('input.mono', fs.readFileSync(path.join(home, 'setup-token.txt'), 'utf8').trim())
    await p.type('input[autocomplete=name]', '王管理'); await p.type('input[autocomplete=username]', 'boss')
    await p.type('input[autocomplete=new-password]', 'Str0ng-Pass-01'); await p.ev("document.querySelectorAll('input[autocomplete=new-password]')[1].focus()"); await p.send('Input.insertText', { text: '不一样' })
    await p.click('创建并进入'); ok('两次密码不一样会提示', await p.has('两次输入的密码不一样'))
    await p.ev("const e=document.querySelectorAll('input[autocomplete=new-password]')[1];e.focus();e.select()"); await p.send('Input.insertText', { text: 'Str0ng-Pass-01' })
    await p.click('创建并进入'); ok('进入后提示先建仓库', await p.until("return document.body.innerText.includes('还没有仓库')"))

    // 建仓库、角色、人员
    await nav('仓库'); await p.click('新建仓库'); await p.type('dialog input', 'docs'); await p.click('新建'); ok('仓库已建好', await p.until("return !!document.querySelector('article')"))
    const mk = spawnSync('svnmucc', ['-m', 'i', '-U', `file://${home}/repo/docs`, ...TOPS.flatMap((d) => ['mkdir', d]), 'mkdir', '05_客户项目/01_甲公司', 'mkdir', '05_客户项目/02_乙公司', 'mkdir', '05_客户项目/01_甲公司/01_需求', 'mkdir', '94_限权资料/01_商务合同'], { encoding: 'utf8' })
    ok('准备目录', mk.status === 0, mk.stderr)
    await nav('人员与角色')
    for (const r of ['外部人员', '技术人员']) { await p.click('新建角色'); await p.type('dialog input', r); await p.click('保存'); await p.zz(250) }
    await p.click('新建账号'); await p.click('批量'); await p.type('dialog textarea', '张三 zhangsan\n没有账号的人')
    ok('名单有错时不能提交', (await text()).includes('这一行没有账号') && await p.ev("return document.querySelector('dialog button.main').disabled"))
    const names = ['张三 zhangsan', 'lisi 李四', '王五，wangwu', ...Array.from({ length: 17 }, (_, i) => `同事${'甲乙丙丁戊己庚辛壬癸子丑寅卯辰巳午'[i]} user${i}`)]
    await p.type('dialog textarea', names.join('\n')); await select('角色', '技术人员'); await p.click('新建')
    ok('批量建好 20 人', await p.until("return document.querySelectorAll('dialog code').length===20"), await toast())
    await shot('一次性密码')
    const pass = await p.ev("return Object.fromEntries([...document.querySelectorAll('dialog .row')].map(r=>[r.querySelector('small').innerText,r.querySelector('code').innerText]))")
    await p.ev("navigator.clipboard.writeText=async t=>{window.__copied=t}"); await p.click('复制给 TA'); await p.key('Escape'); ok('没全部复制前关不掉密码窗口', await p.ev("return !!document.querySelector('dialog[open]')&&document.querySelector('dialog button.main').disabled"))
    await p.click('复制全部'); ok('复制全部', (await p.ev('return window.__copied')).split('\n').length === 20)
    await p.click('复制给 TA', 'dialog .btn.sm'); ok('发给本人的内容齐全', /账号：.+\n密码：.+\n登录 http:.+ 查看/.test(await p.ev('return window.__copied')), await p.ev('return window.__copied')); await p.click('完成')
    ok('人员页显示在用人数', await p.has('在用 21 人')); await shot('人员')
    await p.type('input[type=search]', 'zhang'); await p.zz(100); ok('搜人', await p.ev("return document.querySelectorAll('table.list tbody tr').length") === 1)

    // 目录权限
    await nav('目录权限'); await ready()
    const fit = async () => p.ev("const t=document.querySelector('.tbl');return [t.scrollWidth,t.clientWidth,document.documentElement.scrollWidth,innerWidth]")
    let w = await fit(); ok('1440 宽一屏放下 14 列', w[0] <= w[1] && w[2] <= w[3], w)
    ok('人多的角色排前面', await p.ev("return document.querySelector('.role b').innerText") === '技术人员')
    ok('新仓库默认谁都看不到', (await cell('张三 整个仓库')).endsWith('看不到'))
    await p.click('技术人员 整个仓库'); ok('菜单弹出', await p.ev("return !!document.querySelector('.menu')")); await shot('权限菜单')
    ok('焦点在当前选项上', await p.ev("return document.activeElement.closest('.menu')?.querySelector('.on')===document.activeElement"))
    await p.key('Escape'); ok('Esc 关闭并回到格子', await p.ev("return !document.querySelector('.menu')&&document.activeElement.classList.contains('cell')"))
    await p.click('技术人员 整个仓库'); await pick('可改'); ok('角色改完，人跟着变', (await cell('张三 02_测试')).endsWith('可改')); ok('提示还没生效', await p.has('1 处修改'))
    await p.click('技术人员 94_限权资料'); await pick('看不到'); await p.click('张三 94_限权资料'); await pick('只看'); ok('最后一行也点得到', await p.click('王五 94_限权资料').then(() => p.ev("return !!document.querySelector('.menu')"))); await p.key('Escape')
    await nav('仓库'); ok('没保存就离开会提醒', await p.has('修改还没保存')); await p.click('留下继续')
    await p.click('检查并保存'); await shot('确认修改'); ok('确认框列出全部修改', (await p.ev("return document.querySelectorAll('dialog .rv>div').length")) === 3)
    await p.click('保存并生效'); ok('保存成功', await p.until("return (document.querySelector('.toast')?.innerText||'').includes('权限已生效')")); await shot('矩阵')
    const can = (u, d) => svn(u, pass[u], 'ls', url(d)).status === 0
    ok('svn 实际：角色能看普通目录', can('lisi', '/02_测试')); ok('svn 实际：角色看不到限权目录', !can('lisi', '/94_限权资料')); ok('svn 实际：单独放开的人能看', can('zhangsan', '/94_限权资料')); ok('svn 实际：只看的人不能提交', svn('zhangsan', pass.zhangsan, 'mkdir', url('/94_限权资料/x'), '-m', 'x').status !== 0)

    // 更细的目录
    await p.click('李四', '.person'); await p.zz(250); await p.click('05_客户项目', '.n'); await p.zz(500); await p.click('02_乙公司 可改'); await pick('看不到'); await shot('人员目录树'); await p.click('好了')
    ok('矩阵提示下级还有设置', await p.ev("return !!document.querySelector('.dp')"))
    await p.click('检查并保存'); await p.click('保存并生效'); await p.zz(600); ok('svn 实际：细目录生效', !can('lisi', '/05_客户项目/02_乙公司') && can('lisi', '/05_客户项目/01_甲公司'))
    await p.ev("document.querySelector('.only input').click()"); await p.zz(150); ok('只看单独设过的人', await p.ev("return document.querySelectorAll('.person').length") === 2); await p.ev("document.querySelector('.only input').click()")
    await p.click('94', 'th button'); await p.zz(400); ok('谁能访问', /看不到\s*2\d 人|看不到\s*20 人/.test(await text()) && (await text()).includes('张三')); await shot('谁能访问'); await p.key('Escape'); await p.zz(150)

    // 两个管理员同时改
    await p.click('李四 01_研发'); await pick('只看')
    await p.ev(`const r=(await(await fetch('/api/repos')).json())[0],q=await(await fetch('/api/perm?repoId='+r.id)).json(),u=(await(await fetch('/api/users')).json()).users.find(x=>x.name==='wangwu');await fetch('/api/perm/save',{method:'POST',headers:{'X-Requested-With':'svnwebui'},body:JSON.stringify({repoId:r.id,ver:q.ver,changes:[{type:'user',id:u.id,path:'/01_研发',level:'r'}]})})`)
    await p.click('检查并保存'); await p.click('保存并生效'); await p.zz(500); ok('撞车时提示并刷新', (await toast()).includes('别人刚改过') && (await cell('王五 01_研发')).endsWith('只看') && (await cell('李四 01_研发')).endsWith('只看'), [await toast(), await cell('李四 01_研发')])
    ok('自己的修改还在，不用重做', await p.has('1 处修改')); await p.click('检查并保存'); await p.click('保存并生效'); await p.zz(500); ok('再保存就成功', svn('lisi', pass.lisi, 'mkdir', url('/01_研发/x'), '-m', 'x').status !== 0 && can('lisi', '/01_研发'))

    // 设过权限的目录被改名：提示并能清掉
    spawnSync('svnmucc', ['-m', 'mv', '-U', `file://${home}/repo/docs`, 'cp', 'HEAD', '05_客户项目/02_乙公司', '05_客户项目/03_乙公司改名', 'rm', '05_客户项目/02_乙公司'])
    await nav('仓库'); await nav('目录权限'); await ready(); ok('目录改名后提醒', await p.has('有 1 处权限设在已改名或删除的目录上')); await p.click('查看'); await shot('失效目录'); await p.click('清掉这些设置'); await p.click('检查并保存'); await p.click('保存并生效'); await p.zz(500); ok('清掉后不再提醒', !(await p.has('已改名或删除的目录上')))
    spawnSync('svnmucc', ['-m', 'mv', '-U', `file://${home}/repo/docs`, 'mv', '05_客户项目/03_乙公司改名', '05_客户项目/02_乙公司'])

    // 切换仓库时下一个仓库读不出来，不能把修改存错地方
    await p.ev(`await fetch('/api/repos/create',{method:'POST',headers:{'X-Requested-With':'svnwebui'},body:JSON.stringify({name:'second'})})`); await p.goto(base + '/#/perm'); await p.send('Page.reload'); await p.zz(700); await ready(); await p.click('docs', '.seg button'); await ready()
    await p.click('李四 02_测试'); await pick('看不到'); await p.ev("window.__f=fetch;window.fetch=(u,o)=>String(u).includes('/api/perm?')?Promise.reject(1):window.__f(u,o)"); await p.click('second', '.seg button'); await p.click('不保存，切换'); await p.zz(300); ok('读不到时不留下上个仓库的修改', !(await p.has('处修改')) && await p.has('没有读到这个仓库')); await p.ev('window.fetch=window.__f'); await p.click('重试'); await p.zz(500); ok('重试后正常', !(await p.has('没有读到这个仓库'))); await p.click('docs', '.seg button'); await ready()
    await nav('项目负责人'); ok('换页面后还是刚才的仓库', await p.ev("return document.querySelector('.seg .on').innerText") === 'docs')
    await p.ev(`const r=(await(await fetch('/api/repos')).json()).find(x=>x.name==='second');await fetch('/api/repos/remove',{method:'POST',headers:{'X-Requested-With':'svnwebui'},body:JSON.stringify({id:r.id,confirm:'second'})})`); await p.send('Page.reload'); await p.zz(800)

    // 负责人、仓库、记录、服务
    await nav('项目负责人'); await select('01_甲公司 负责人', '李四'); await p.zz(300); await p.click('01_甲公司 参与人'); await p.click('张三', 'label'); await p.click('王五', 'label'); await p.zz(300); await p.click('好了'); await select('02_乙公司 状态', '在做'); await p.zz(300); ok('缺负责人计数', await p.has('缺负责人 1')); await shot('负责人')
    await nav('仓库'); await p.click('设置', 'article button'); await p.click('设为只读'); await p.click('保存'); await p.zz(500); ok('只读生效', svn('lisi', pass.lisi, 'mkdir', url('/02_测试/x'), '-m', 'x').status !== 0 && can('lisi', '/02_测试')); await p.click('设置', 'article button'); await p.click('设为只读'); await p.click('保存'); await p.zz(400); await shot('仓库')
    await p.click('设置', 'article button'); await p.click('从列表移除'); ok('移除要输仓库名', await p.ev("return [...document.querySelectorAll('dialog[open] footer button')].pop().disabled")); await p.click('取消'); await p.click('取消')
    await nav('记录'); ok('操作有记录', await p.has('李四 在 docs/05_客户项目/02_乙公司：跟随上级 → 看不到')); await shot('记录'); await p.click('docs 提交'); await p.zz(500); ok('提交记录', await p.has('r1'))
    await nav('服务设置'); ok('服务运行中', await p.has('SVN 服务正在运行')); await p.click('立即备份'); ok('页面上能备份', await p.until("return document.body.innerText.includes('最近一次成功')", 15000)); await shot('服务')

    await nav('目录权限'); await ready(); ok('每个格子都直接写出权限', await p.ev("return [...document.querySelectorAll('.tbl .cell')].every(e=>{const t=e.querySelector('.lv');return ['可改','只看','看不到'].includes(t.innerText)&&e.getAttribute('aria-label').endsWith(t.innerText)&&t.scrollWidth<=t.clientWidth+1})"))

    // 小屏
    for (const [a, b, t] of [[1280, 720, '笔记本'], [390, 844, '手机']]) {
      await p.size(a, b)
      for (const t2 of ['目录权限', '人员与角色', '项目负责人', '仓库', '记录', '我的 SVN']) { await nav(t2); const v = await p.ev("const m=document.querySelector('main');return [document.documentElement.scrollWidth,innerWidth,m.scrollWidth,m.clientWidth]"); ok(`${t} ${t2} 没有撑破页面`, v[0] <= v[1] && v[2] <= v[3], v); if (t2 === '目录权限') { await ready(); await shot(t + '矩阵') } if (a < 500 && t2 !== '目录权限') await shot(t + t2.replace(' ', '')) }
    }
    await p.size(1440, 900)

    // 普通用户
    await p.click('退出登录'); await p.until("return !!document.querySelector('input[type=password]')"); await login('lisi', 'wrong'); ok('密码不对有提示', await p.has('账号或密码不对')); await login('lisi', pass.lisi)
    ok('普通用户只看到自己的页面', await p.until("return document.querySelectorAll('nav button').length===1") && await p.until("return document.body.innerText.includes('我的项目')"), await text()); await shot('普通用户')
    await p.ev("navigator.clipboard.writeText=async t=>{window.__copied=t}"); await p.click('复制地址', '.pj button'); const mine = await p.ev('return window.__copied'); ok('我的项目地址能直接检出', svn('lisi', pass.lisi, 'ls', mine).stdout.includes('01_需求'), mine)
    await p.type('input[autocomplete=current-password]', pass.lisi); await p.type('input[autocomplete=new-password]', 'Lisi-new-2027!'); const set2 = (t) => p.ev(`const e=document.querySelectorAll('input[autocomplete=new-password]')[1];e.focus();e.select()`).then(() => p.send('Input.insertText', { text: t }))
    ok('密码包含账号名会被拒', await set2('Lisi-new-2027!').then(() => p.click('修改密码', 'button')).then(async () => (await p.zz(300), (await toast()).includes('不能包含账号名'))))
    await p.type('input[autocomplete=new-password]', 'Brand-New-2027!'); await set2('Brand-New-2027!'); await p.click('修改密码', 'button'); await p.zz(500); ok('自己改密码后 SVN 马上可用', svn('lisi', 'Brand-New-2027!', 'ls', url()).status === 0, await toast())
    ok('没有脚本错误', !p.errors.length, p.errors)
  })
} catch (e) {
  ok('流程中断：' + e.message, false, e.stack)
} finally {
  app.kill()
  await new Promise((r) => (app.exitCode !== null || app.signalCode ? r() : app.once('exit', r)))
  // svnserve 是独立进程，只停这次测试自己启动的
  for (const f of fs.readdirSync(home, { recursive: true }).filter((f) => f.endsWith('.pid'))) { const id = Number(fs.readFileSync(path.join(home, f), 'utf8')); if (id && spawnSync('ps', ['-p', id, '-o', 'command='], { encoding: 'utf8' }).stdout.includes(home)) process.kill(id) }
  if (bad && process.env.KEEP) console.log('现场保留在', home)
  else fs.rmSync(home, { recursive: true, force: true })
}
console.log(`共 ${n} 项，失败 ${bad}`)
process.exit(bad ? 1 : 0)
