// 极简浏览器驱动：直接用 Chrome 调试协议，不需要额外依赖。结束时关闭浏览器并清理临时目录
import { spawn } from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'

const zz = (ms) => new Promise((r) => setTimeout(r, ms))
const CHROME = process.env.CHROME || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'

export async function withPage(fn, { width = 1440, height = 900 } = {}) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'svnwebui-ui-'))
  const child = spawn(CHROME, ['--headless=new', '--no-first-run', '--remote-debugging-port=0', `--user-data-dir=${dir}`, 'about:blank'], { stdio: 'ignore' })
  const exited = new Promise((r) => child.once('exit', r))
  let ws
  try {
    let port
    for (let i = 0; i < 100 && !port; i++) { await zz(100); try { port = fs.readFileSync(path.join(dir, 'DevToolsActivePort'), 'utf8').split('\n')[0] } catch {} }
    const t = (await (await fetch(`http://127.0.0.1:${port}/json/list`)).json()).find((x) => x.type === 'page')
    ws = new WebSocket(t.webSocketDebuggerUrl)
    await new Promise((r) => (ws.onopen = r))
    let n = 0
    const wait = {}, errors = []
    ws.onmessage = (e) => {
      const m = JSON.parse(e.data)
      if (m.id) wait[m.id]?.(m)
      if (m.method === 'Runtime.exceptionThrown') errors.push(m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text)
      if (m.method === 'Log.entryAdded' && m.params.entry.level === 'error' && !/status of (4\d\d)/.test(m.params.entry.text)) errors.push(m.params.entry.text)
    }
    const send = (method, params = {}) => new Promise((r) => { wait[++n] = r; ws.send(JSON.stringify({ id: n, method, params })) })
    for (const d of ['Runtime', 'Page', 'Log']) await send(d + '.enable')
    const size = (w, h) => send('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: 1, mobile: false })
    await size(width, height)
    const ev = async (js) => {
      const r = await send('Runtime.evaluate', { expression: `(async()=>{${js}})()`, awaitPromise: true, returnByValue: true })
      if (r.result.exceptionDetails) throw new Error(r.result.exceptionDetails.exception.description)
      return r.result.result.value
    }
    const FIND = `const vis=e=>{const r=e.getBoundingClientRect();return r.width>0&&r.height>0};const top=()=>[...document.querySelectorAll('dialog[open]')].pop()||document;
      const find=(t,sel)=>{const L=[...top().querySelectorAll(sel||'button,a,summary,label,[role=menuitemradio]')].filter(vis);const x=e=>(e.innerText||e.getAttribute('aria-label')||'').trim();return L.find(e=>x(e)===t||e.getAttribute('aria-label')===t)||L.find(e=>x(e).includes(t)||(e.getAttribute('aria-label')||'').includes(t))};`
    const page = {
      send, ev, size, errors, zz,
      goto: async (u) => { await send('Page.navigate', { url: u }); await zz(700) },
      has: (t) => ev(`return document.body.innerText.includes(${JSON.stringify(t)})`),
      until: async (js, ms = 6000) => { for (const end = Date.now() + ms; Date.now() < end; await zz(80)) if (await ev(js)) return true; return false },
      click: async (t, sel) => {
        const p = await ev(`${FIND}const e=typeof ${JSON.stringify(t)}==='string'?find(${JSON.stringify(t)},${JSON.stringify(sel || '')}):null;if(!e)return null;e.scrollIntoView({block:'nearest',inline:'nearest'});await new Promise(r=>setTimeout(r,60));const r=e.getBoundingClientRect();return[r.x+r.width/2,r.y+r.height/2]`)
        if (!p) throw new Error('页面上找不到：' + t)
        for (const type of ['mousePressed', 'mouseReleased']) await send('Input.dispatchMouseEvent', { type, x: p[0], y: p[1], button: 'left', clickCount: 1 })
        await zz(180)
      },
      type: async (sel, text) => {
        const okk = await ev(`${FIND}const e=top().querySelector(${JSON.stringify(sel)});if(!e)return false;e.focus();e.select?.();return true`)
        if (!okk) throw new Error('找不到输入框：' + sel)
        await send('Input.insertText', { text })
        await zz(60)
      },
      key: async (key) => { for (const type of ['keyDown', 'keyUp']) await send('Input.dispatchKeyEvent', { type, key, code: key, windowsVirtualKeyCode: { Escape: 27, Enter: 13, ArrowDown: 40, Tab: 9 }[key] }); await zz(120) },
      shot: async (f) => { await zz(250); fs.writeFileSync(f, Buffer.from((await send('Page.captureScreenshot')).result.data, 'base64')) },
    }
    return await fn(page)
  } finally {
    if (ws?.readyState === 1) ws.send(JSON.stringify({ id: 999999, method: 'Browser.close' }))
    if (!(await Promise.race([exited.then(() => true), zz(5000)]))) child.kill()
    await exited
    fs.rmSync(dir, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 })
  }
}
