"""Index the files actually unpacked into the guest for dpkg and APT."""
import pathlib, subprocess, sys
root, cache = map(pathlib.Path,sys.argv[1:])
db=root/'var/lib/dpkg'
info=db/'info'
info.mkdir(parents=True,exist_ok=True)
for path in ('updates','parts','triggers'):
    (db/path).mkdir(exist_ok=True)
with (db/'status').open('w') as stream:
    for line in open('engine/arm64.lock'):
        deb=cache/pathlib.Path(line.split()[1]).name
        control=subprocess.check_output(['dpkg-deb','-f',deb],text=True)
        name=control.split('Package: ',1)[1].splitlines()[0]
        if name.startswith('linux-image-'): continue
        if 'Multi-Arch: same' in control: name+=':arm64'
        print(control.rstrip().replace('\n','\nStatus: install ok installed\n',1),file=stream)
        print(file=stream)
        with (info/(name+'.list')).open('w') as index:
            with subprocess.Popen(['dpkg-deb','--fsys-tarfile',deb],stdout=subprocess.PIPE) as pkg:
                paths=subprocess.check_output(['tar','-tf','-'],stdin=pkg.stdout,text=True)
                for path in paths.splitlines():
                    print(path.removeprefix('.').rstrip('/') or '/.',file=index)
