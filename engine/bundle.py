"""Install only the transitive ELF dependencies and record mobile SONAME aliases."""
from pathlib import Path
import re, shutil, subprocess, sys
prefix=Path(sys.argv[1])/'data/data/com.termux/files/usr'
out=Path(sys.argv[2])
out.mkdir(parents=True,exist_ok=True)
aliases={}
system={'libc.so','libdl.so','libm.so','liblog.so','libandroid.so','libOpenSLES.so','libmediandk.so'}
def install(p,name):
    shutil.copyfile(p,out/name)
    info=subprocess.check_output(['readelf','-d',str(p)],text=True)
    for dep in re.findall(r'NEEDED.*?\[(.*?)\]',info):
        if dep in system or dep in aliases: continue
        packaged=dep if dep.endswith('.so') else dep+'.so'
        aliases[dep]=packaged
        install(prefix/'lib'/dep,packaged)
for exe,name in [('busybox','libtools.so'),('qemu-system-aarch64','libarmvm.so'),('qemu-system-x86_64','libpcvm.so')]:
    install(prefix/'bin'/exe,name)
Path('assets/aliases.txt').write_text(''.join(f'{k} {v}\n' for k,v in sorted(aliases.items()) if k!=v))
for name in ['bios-256k.bin','linuxboot_dma.bin','kvmvapic.bin']:
    shutil.copyfile(prefix/'share/qemu'/name,Path('assets')/name)
