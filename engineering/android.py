"""Linux SDK adapters. Only fixed operations can request a tool invocation."""
from pathlib import Path
import os
import re
import tempfile
import xml.etree.ElementTree as ET
import zipfile

from engineering.project import digest

ROOT = Path(__file__).resolve().parents[1]
SDK = ROOT/'.sdk'
TOOLS = SDK/'android-15'
ANDROID = SDK/'android-35/android.jar'
ECJ = SDK/'ecj-3.39.0.jar'
KEY = SDK/'debug.jks'
STDLIB = SDK/'kt/kotlin-stdlib-2.1.21.jar'
KOTLIN = ['java','-cp',SDK/'kt/*','org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect']
SMALI = ['java','-cp',SDK/'smali/*','org.jf.smali.Main']
BAKSMALI = ['java','-cp',SDK/'smali/*','org.jf.baksmali.Main']
INSPECT = tuple(TOOLS/name for name in ('aapt2','dexdump','apksigner','zipalign'))
BUILD = ('java', ECJ, ANDROID, KEY, TOOLS/'d8', *INSPECT)


def validate_zip(apk):
    if apk.stat().st_size > 128 << 20:
        raise ValueError('APK exceeds 128 MiB')
    with zipfile.ZipFile(apk) as z:
        names = set(z.namelist())
        if (len(names) != len(z.filelist) or len(names)>20000 or
                sum(i.file_size for i in z.filelist) > 256 << 20 or
                not {'AndroidManifest.xml','resources.arsc','classes.dex'} <= names or z.testzip()):
            raise ValueError('Corrupt, incomplete or unsupported APK')


def inspect(job, apk, directory):
    validate_zip(apk)
    def read(name, exe, *args):
        output = job.run(name, TOOLS/exe, *args, apk, cwd=directory, tool='apk.inspect')
        (directory/(name+'.txt')).write_text(output)
        return output
    read('alignment','zipalign','-c','4')
    cert = read('signature','apksigner','verify','--verbose','--print-certs')
    identifier = re.search(r'certificate SHA-256 digest: ([a-f0-9]{64})',cert)
    manifest = read('manifest','aapt2','dump','xmltree','--file','AndroidManifest.xml')
    resources = read('resources','aapt2','dump','resources')
    classes = read('dex','dexdump','-l','xml')
    package = re.search(r'^Package name=(\S+)', resources, re.M)
    if not identifier or not package or 'package="'+package[1]+'"' not in manifest:
        raise ValueError('Certificate or package validation failed')
    index = {}
    for pkg in ET.fromstring(classes).findall('package'):
        for cls in pkg.findall('class'):
            name = pkg.get('name')+'.'+cls.get('name')
            index[name] = [m.get('name') for m in cls.findall('method')]
    if not index:
        raise ValueError('No classes found')
    import json
    (directory/'classes.json').write_text(json.dumps(index,indent=2))
    return dict(sha256=digest(apk), signer=identifier[1], bytes=apk.stat().st_size,
                package=package[1], classes=len(index), methods=sum(map(len,index.values()))), index, resources


def check_resources(dump, expected):
    compiled = {}
    key = None
    for line in dump.splitlines():
        header = re.match(r'\s*resource 0x\w+ (\S+)',line)
        if header:
            key = header[1]
        elif line.strip().startswith('() '):
            compiled[key] = line.strip()[3:]
    for (_,kind,name), value in expected.items():
        got = compiled.get(kind+'/'+name, '')
        if not (got == '"'+value+'"' if kind=='string' else got.lower() == '#ff'+value[1:].lower()):
            raise ValueError('Missing or incorrect compiled value for '+kind+'/'+name)


def build(job, project, target, filename, keys):
    target.mkdir()
    with tempfile.TemporaryDirectory(dir=job.path) as temp:
        d = Path(temp)
        def run(label, *args):
            job.run(label, *args, cwd=d)
        source = project.root
        run('compile resources',TOOLS/'aapt2','compile','--dir',source/'res','-o','resources.zip')
        assets = ['-A',source/'assets'] if (source/'assets').is_dir() else []
        run('link resources',TOOLS/'aapt2','link','-I',ANDROID,'--manifest',source/'AndroidManifest.xml',
            *assets,'--java','generated','-o','base.apk','resources.zip')
        java = [*project.java, *sorted((d/'generated').rglob('*.java'))]
        libraries = [STDLIB] if project.kotlin else []
        if project.kotlin:
            run('compile Kotlin', *KOTLIN, '-no-jdk','-jvm-target','1.8',
                '-classpath',os.pathsep.join(map(str,[ANDROID,STDLIB])), '-d','classes', *project.kotlin, *java)
        run('compile Java','java','-jar',ECJ,'-8','-proc:none','-encoding','UTF-8',
            '-bootclasspath',os.pathsep.join(map(str,[ANDROID,TOOLS/'core-lambda-stubs.jar'])),
            '-classpath',os.pathsep.join(map(str,[d/'classes',*libraries])),'-d','classes', *java)
        with zipfile.ZipFile(d/'input.jar','w') as jar:
            for f in sorted((d/'classes').rglob('*.class')):
                jar.write(f,f.relative_to(d/'classes'))
        run('compile DEX',TOOLS/'d8','--min-api',str(project.minimum),'--lib',ANDROID,'--output',d,'input.jar',*libraries)
        with zipfile.ZipFile(d/'base.apk','a') as z:
            for dex in sorted(d.glob('classes*.dex')):
                z.write(dex,dex.name)
        run('align',TOOLS/'zipalign','4','base.apk','aligned.apk')
        apk = target/filename
        run('debug sign',TOOLS/'apksigner','sign','--ks',KEY,'--ks-pass','pass:android',
            '--key-pass','pass:android','--out',apk,'aligned.apk')
        result, index, resources = inspect(job, apk, target)
        if result['package'] != project.package or not set(project.activities) <= set(index):
            raise ValueError('Manifest activity missing from DEX or package changed')
        check_resources(resources,{key:project.values[key] for key in keys})
        result['apk'] = str(Path('verified')/target.name/filename)
        return result


def analyze_build(job, apk, staged):
    """Decode a verified local build. Bundles are unsigned and intended for validation only."""
    from engineering.manager import APKTOOL, JADX, BUNDLE
    def run(label, *args):
        return job.run(label,*args,cwd=staged,tool='build.analyze')
    run('decode XML',*APKTOOL,'d','-s','-p','framework','-o','decoded',apk)
    manifest = ET.parse(staged/'decoded/AndroidManifest.xml').getroot()
    run('recover Java','java','-Duser.home='+str(staged),*JADX[1:],'--no-res','-j','2','-d','recovered',apk)
    files = list((staged/'recovered').rglob('*.java'))
    if not files or not manifest.get('package'):
        raise ValueError('No reconstructed source or manifest')
    run('convert to protobuf',TOOLS/'aapt2','convert','--output-format','proto','-o','proto.apk',apk)
    with zipfile.ZipFile(staged/'proto.apk') as z, zipfile.ZipFile(staged/'base.zip','w') as module:
        for path in z.namelist():
            if path=='AndroidManifest.xml':
                name='manifest/'+path
            elif re.fullmatch('classes[0-9]*[.]dex',path):
                name='dex/'+path
            elif path.startswith(('res/','assets/','lib/')) or path=='resources.pb':
                name=path
            else:
                continue
            module.writestr(name,z.read(path))
    run('build unsigned bundle',*BUNDLE,'build-bundle','--modules=base.zip','--output=app.aab')
    report=run('validate bundle',*BUNDLE,'validate','--bundle=app.aab')
    (staged/'bundle.txt').write_text(report)
    return dict(project=manifest.get('package'),recoveredFiles=len(files),bundleSha256=digest(staged/'app.aab'))
