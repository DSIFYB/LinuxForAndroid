import hashlib,sys,subprocess
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor

def get(fields):
    digest,rel=fields
    base='https://packages.termux.dev/apt/termux-main/' if 'android.lock' in sys.argv[1] else 'https://deb.debian.org/debian/'
    if rel.startswith('pool/updates/'):base='https://deb.debian.org/debian-security/'
    path=cache/Path(rel).name
    if not path.exists() or hashlib.sha256(path.read_bytes()).hexdigest()!=digest:
        subprocess.run(['curl','-fsSL','--retry','2',base+rel,'-o',str(path)],check=True)
    if hashlib.sha256(path.read_bytes()).hexdigest()!=digest:
        raise ValueError(rel)

cache=Path(sys.argv[2])
cache.mkdir(parents=True,exist_ok=True)
with ThreadPoolExecutor(8) as pool:
    list(pool.map(get,[s.split() for s in open(sys.argv[1])]))
