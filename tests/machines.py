"""Integration test against a disposable copy of the bundled machine disk."""
from pathlib import Path
import os, secrets, socket, subprocess, tempfile, time

assets=Path('assets').resolve()
cache=Path(os.environ.get('ENGINE_CACHE','.engine')).resolve()
with tempfile.TemporaryDirectory() as temp:
    root=Path(temp)
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-d',temp,
                    'src/Exchange.java','tests/ExchangeTest.java','src/Rfb.java','src/RfbKeyboard.java','tests/Frame.java','src/Usage.java','tests/UsageTest.java'],check=True)
    pc=['qemu-system-x86_64','-L',str(assets),'-machine','pc','-cpu','max','-m','384',
        '-nodefaults','-kernel',str(assets/'pc.bin'),'-initrd',str(assets/'pc.img'),
        '-append','console=ttyS0 loglevel=3','-display','none','-monitor','none',
        '-no-reboot','-serial','stdio']
    with socket.socket() as sock:
        sock.bind(('127.0.0.1',0))
        port=str(sock.getsockname()[1])
    password=secrets.token_hex(4)
    disk=cache/'images/debian.raw'
    args=['qemu-system-aarch64','-machine','virt','-cpu','cortex-a72','-smp','2','-m','1024',
          '-accel','tcg','-kernel',str(assets/'kernel.bin'),'-initrd',str(assets/'init.img'),
          '-append',f'console=ttyAMA0 loglevel=4 pocket.pass={password} pocket.size=1024x640',
          '-drive',f'if=none,id=root,file={disk},format=raw','-device','virtio-blk-device,drive=root',
          '-netdev',f'user,id=lan,hostfwd=tcp:127.0.0.1:{port}-:5901','-device','virtio-net-device,netdev=lan',
          '-device','virtio-rng-device','-display','none','-monitor','none','-serial','stdio','-no-reboot']
    def boot(command,steps):
        with (root/'guest.log').open('wb') as log:
            vm=subprocess.Popen(command,stdin=subprocess.PIPE,stdout=log,stderr=subprocess.STDOUT)
            try:
                def send(s):
                    vm.stdin.write((s+'\n').encode())
                    vm.stdin.flush()
                def wait(s,retry=None):
                    end=time.time()+(600 if s in ('POCKET_INSTALL_OK','Example Domain') else 240)
                    next_attempt=time.time()+6
                    while time.time()<end:
                        data=(root/'guest.log').read_text(errors='replace')
                        if 'POCKET_NET_FAILED' in data:
                            raise RuntimeError(data[-4500:])
                        if retry == 'windows':
                            found = any(line.startswith('POCKET_WINDOW ') and s.lower() in line.lower()
                                        for line in data.splitlines())
                        else:
                            found = s in data
                        if found:
                            print('OK',s,flush=True)
                            return
                        if vm.poll() is not None:break
                        if retry and time.time()>=next_attempt:
                            send(retry); next_attempt=time.time()+6
                        time.sleep(.5)
                    raise RuntimeError(s+' missing: '+data[-2500:])
                steps(send,wait)
                vm.wait(30)
            finally:
                if vm.poll() is None:vm.kill();vm.wait()
                if os.getenv('POCKET_LOG'):
                    with open(os.environ['POCKET_LOG'],'ab') as out:out.write((root/'guest.log').read_bytes())
    def x64(send,wait):
        wait('x86_64')
        wait('/root #')
        send('poweroff -f')
    def arm(send,wait):
        wait('POCKET_DISPLAY')
        send('check')
        wait('POCKET_APT_OK')
        wait('Hello, world!')
        wait('uid=0(root)')
        with subprocess.Popen(['java','-cp',temp,'dev.linuxpocket.ExchangeTest'],
                              stdout=subprocess.PIPE,text=True) as transfer:
            for cmd in transfer.stdout:
                if not cmd.startswith('transfer '):raise RuntimeError('Invalid transfer request')
                send(cmd.strip())
            if transfer.wait():raise RuntimeError('Exchange round trip failed')
        print('OK binary exchange',flush=True)
        wait('POCKET_WORKSPACE')
        for width in [768,1280]:
            subprocess.run(['java','-cp',temp,'dev.linuxpocket.Frame',port,password,
                           '/tmp/xfce-%d.png'%width,str(width)],check=True,timeout=45)
            print('RFB',width,flush=True)
        send('right')
        wait('POCKET_TILE right',retry='right')
        for app,title in [('browser','Linux Pocket Offline'),('writer','abiword.Abiword'),('sheet','gnumeric')]:
            send(app)
            wait(title,retry='windows')
        send('stats')
        wait('POCKET_STATS ')
        wait(',gnumeric,',retry='stats')
        time.sleep(2)
        send('stats')
        wait_for_stats = time.monotonic()+45
        while True:
            samples=[line for line in (root/'guest.log').read_text(errors='replace').splitlines()
                     if line.startswith('POCKET_STATS ') and ',gnumeric,' in line]
            if len(samples)>=2:break
            if time.monotonic()>wait_for_stats:raise RuntimeError('Second resource sample missing')
            time.sleep(.5)
        subprocess.run(['java','-cp',temp,'dev.linuxpocket.UsageTest','guest'],
                       input='\n'.join(samples[-2:]),text=True,check=True)
        send('stop')
    def reboot(send,wait):
        wait('POCKET_DISPLAY')
        send('check')
        wait('POCKET_PERSISTED')
        wait('POCKET_WORKSPACE')
        if os.getenv('POCKET_NETWORK_TEST'):
            send('firefox')
            wait('POCKET_HTTPS_OK')
            wait('POCKET_INSTALL_OK')
            wait('Example Domain',retry='windows')
        else:
            send('firefox')
            wait('Linux Pocket Offline',retry='windows')
        send('stop')
    boot(pc,x64)
    if os.getenv('POCKET_NETWORK_TEST'):
        # Inject a test-only guest action in a disposable copy after APK signing.
        fixture=root/'network.raw'
        subprocess.run(['cp','--sparse=always',str(disk),str(fixture)],check=True)
        cmds='rm /usr/local/bin/web\nwrite tests/network /usr/local/bin/web\nset_inode_field /usr/local/bin/web mode 0100755\n'
        subprocess.run(['debugfs','-w','-f','-',str(fixture)],input=cmds,text=True,check=True)
        disk=fixture
    # Copy-on-write backing file keeps the APK disk pristine.
    subprocess.run(['qemu-img','create','-q','-f','qcow2','-F','raw','-b',str(disk),str(root/'test.qcow2')],check=True)
    args[args.index('-drive')+1]=f'if=none,id=root,file={root}/test.qcow2,format=qcow2'
    full=args.copy()
    full[full.index('-append')+1]+=' pocket.desktop=xfce'
    boot(full,arm)
    boot(args,reboot)
