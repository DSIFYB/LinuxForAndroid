"""Run from assets/ with Playwright and Chromium installed."""
import http.server
import threading
import sys
import os
from playwright.sync_api import sync_playwright

ram = int(sys.argv[1]) if len(sys.argv)>1 else 192
with http.server.ThreadingHTTPServer(("127.0.0.1",0),http.server.SimpleHTTPRequestHandler) as server, sync_playwright() as pw:
    threading.Thread(target=server.serve_forever,daemon=True).start()
    browser = pw.chromium.launch(executable_path=None if os.environ.get("GITHUB_ACTIONS") else "/usr/bin/chromium")
    page = browser.new_page()
    page.set_default_timeout(120000)
    def expect(s):
        page.wait_for_function("s=>panel.innerText.includes(s)",arg=s)
        print("OK",s,flush=True)
    def cmd(s):
        page.evaluate("s=>type(s)",s)
        page.evaluate("key(28)")
    page.goto(f"http://127.0.0.1:{server.server_port}/?os=debian&ram={ram}")
    try:
        expect("bash-5.2#")
        expect("Python ready")
        cmd("python3 hello.py")
        expect("Hello from Debian!")
        cmd("nano --version")
        expect("GNU nano")
        cmd("echo 12345 > check")
        page.wait_for_timeout(1000)
        page.evaluate("save()")
        assert page.evaluate("info.textContent")=="Снимок сохранён"
        page.reload()
        expect("bash-5.2#")
        cmd("wc -c check")
        expect("6 check")
        page.evaluate("suspend(true)")
        page.wait_for_function("!vm.is_running()")
        page.evaluate("suspend(false)")
        page.wait_for_function("vm.is_running()")
    finally:
        page.screenshot(path=f"/tmp/debian-{ram}.png")
        print(page.evaluate("panel.innerText"),flush=True)
        browser.close()
        server.shutdown()
