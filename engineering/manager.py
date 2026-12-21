"""Local tool probes. Operation evidence is stored separately from readiness."""
import json
import shutil
import subprocess
from engineering.android import (SDK, ROOT, TOOLS, ANDROID, KOTLIN, ECJ, SMALI, BAKSMALI, KEY)
from engineering.project import digest

APKTOOL = ['java','-jar',SDK/'apktool_2.11.1.jar']
JADX = ['java','-cp',SDK/'jadx/lib/*','jadx.cli.JadxCLI']
BUNDLE = ['java','-jar',SDK/'bundletool-all-1.18.1.jar']


def probe():
    checks = [
        ('Java',['java','-version'],'Run JVM tools'),
        ('ECJ',['java','-jar',ECJ,'-version'],'Compile Java 8'),
        ('AAPT2',[TOOLS/'aapt2','version'],'Compile, link, inspect and convert resources'),
        ('D8',[TOOLS/'d8','--version'],'Compile DEX'),
        ('APKSigner',[TOOLS/'apksigner','version'],'Debug sign and verify certificates'),
        ('Kotlin', KOTLIN+['-version'],'Compile Android Kotlin'),
        ('Apktool',APKTOOL+['--version'],'Decode built resources and manifest'),
        ('JADX',JADX+['--version'],'Recover Java-like source'),
        ('Smali',SMALI+['--version'],'Assemble isolated test DEX'),
        ('Baksmali',BAKSMALI+['--version'],'List classes and disassemble primary DEX'),
        ('Bundletool',BUNDLE+['version'],'Generate and validate unsigned bundle'),
        ('Git',['git','--version'],'Read worker checkout revision'),
        ('ADB',['adb','version'],'List device states only'),
        ('GNU readelf',['readelf','--version'],'Inspect ELF headers and sections')
    ]
    rows = []
    def add(name, version, operation, detail='', ready=True):
        rows.append(dict(name=name,version=version,operation=operation,detail=detail,
                         status='Detected' if ready else 'Unavailable',platform='Linux',
                         install='./setup.sh --engineering and ./build.sh' if name not in
                         ('Git','ADB','GNU readelf','Java') else
                         {'Git':'git','ADB':'Android platform-tools','GNU readelf':'binutils','Java':'Java 21'}[name]))
    def read(args):
        return subprocess.check_output(args,cwd=ROOT,stderr=subprocess.STDOUT,text=True,timeout=15).strip()
    for name, args, operation in checks:
        try:
            version = read(args).splitlines()[0]
            detail = ''
            if name=='Git':
                detail=read(['git','rev-parse','--verify','HEAD'])
            if name=='ADB':
                devices = read(['adb','devices']).splitlines()[1:]
                detail=', '.join(x.split()[-1] for x in devices if x.strip()) or 'No device connected'
            if name=='APKSigner':
                detail='Debug key present' if KEY.exists() else 'Missing debug key'
            add(name,version,operation,detail)
        except (OSError, subprocess.SubprocessError, IndexError) as error:
            add(name,'',operation,str(error)[:180],False)
    expected = {f:sha for sha,f in (x.split() for x in (ROOT/'engineering/sdk.sha256').read_text().splitlines())}
    for path, name, version, operation in [
            (ANDROID,'SDK','API 35','Android platform classpath'),
            (TOOLS/'dexdump','Dexdump','35.0.0','Class and method index'),
            (TOOLS/'zipalign','Zipalign','35.0.0','Align APK and verify alignment')]:
        ok = path.is_file() and digest(path)==expected.get(str(path.relative_to(SDK)))
        add(name,version,operation,'Checksum passed' if ok else 'Missing or checksum failed',ok)
    return rows
