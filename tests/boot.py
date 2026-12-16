from playwright.sync_api import sync_playwright
import http.server,threading
srv=http.server.ThreadingHTTPServer(('127.0.0.1',0),http.server.SimpleHTTPRequestHandler)
threading.Thread(target=srv.serve_forever,daemon=True).start()
with sync_playwright() as p:
 b=p.chromium.launch(executable_path='/usr/bin/chromium',args=['--disable-dev-shm-usage'])
 page=b.new_page()
 page.on('console',lambda m:print(m.text[:180],flush=True))
 page.on('pageerror',lambda m:print(m,flush=True))
 page.goto('http://127.0.0.1:%s/'%srv.server_port)
 page.wait_for_function('ready',timeout=20000)
 page.wait_for_function('panel.innerText.includes("Booting Core") || canvas.width>600',timeout=90000)
 page.evaluate("suspend(true)")
 page.wait_for_function("!vm.is_running()")
 page.evaluate("suspend(false)")
 page.evaluate("save()")
 assert page.evaluate('info.textContent')=='Снимок сохранён'
 page.reload()
 page.wait_for_function("ready && vm.is_running()",timeout=30000)
 print('Snapshot restored',flush=True)
 for i in range(60):
  page.wait_for_timeout(3000)
  page.screenshot(path='/tmp/desktop.png')
  if page.evaluate('canvas.width>600 && canvas.offsetWidth>0'):
   page.wait_for_timeout(8000)
   page.screenshot(path='/tmp/desktop.png')
   print('VGA graphical mode',flush=True)
   break
 else: raise AssertionError("No graphical mode")
