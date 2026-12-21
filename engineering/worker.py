"""Fixed, local Studio Card build operations. Never executes code from imported packages."""
import argparse
from dataclasses import dataclass, asdict
import hashlib
import json
from pathlib import Path
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import uuid
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
SDK = ROOT/'.sdk'
TOOLS = SDK/'android-15'
ANDROID = SDK/'android-35/android.jar'
ECJ = SDK/'ecj-3.39.0.jar'
KEY = SDK/'debug.jks'
SAMPLE = ROOT/'engineering/sample'
PACKAGE = 'com.blacklabs.studiocard'

@dataclass(frozen=True)
class Plan:
    greeting: str
    accent: str
    tool: str = 'card.build'
    project: str = PACKAGE

    def validate(self):
        if self.tool != 'card.build' or self.project != PACKAGE:
            raise ValueError('Unknown tool or project')
        if not isinstance(self.greeting,str) or not re.fullmatch(r'[\w .,!?-]{1,64}',self.greeting) or not self.greeting.strip():
            raise ValueError('Use 1–64 letters, digits, spaces or simple punctuation')
        if not isinstance(self.accent,str) or not re.fullmatch('#[0-9A-Fa-f]{6}',self.accent):
            raise ValueError('Invalid accent')
        return self

@dataclass(frozen=True)
class Tool:
    permission: str
    dependencies: tuple
    output: str
    timeout: int = 60

REGISTRY = {
    'card.build': Tool('approve-sample-build', ('java', ECJ, ANDROID, KEY, TOOLS/'aapt2',
        TOOLS/'d8', TOOLS/'zipalign', TOOLS/'apksigner', TOOLS/'dexdump'), 'signed APK and inspection evidence'),
    'card.inspect': Tool('read-staged-package', (TOOLS/'aapt2', TOOLS/'dexdump', TOOLS/'apksigner',
        TOOLS/'zipalign'), 'manifest, resources, classes, methods, certificate and alignment'),
}

def missing(spec):
    return [str(p) for p in spec.dependencies if not (p.is_file() if isinstance(p,Path) else shutil.which(p))]

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

class Job:
    def __init__(self, parent):
        self.id = uuid.uuid4().hex
        self.path = parent/self.id
        self.path.mkdir(parents=True)
        self.events = []
        self.start = time.monotonic()

    def run(self, step, *args, cwd, tool='card.build'):
        spec = REGISTRY[tool]
        started = time.monotonic()
        record = dict(step=step, tool=tool, permission=spec.permission, status='running')
        self.events.append(record)
        print(json.dumps(record), flush=True)
        try:
            with subprocess.Popen(list(map(str,args)), cwd=cwd, stdin=subprocess.DEVNULL,
                                  stdout=subprocess.PIPE, stderr=subprocess.STDOUT, start_new_session=True) as child:
                try:
                    data = child.communicate(timeout=spec.timeout)[0].decode('utf8','replace')
                except BaseException:
                    # Cancel the active tool and any JVM it started.
                    import os
                    try:
                        os.killpg(child.pid,signal.SIGKILL)
                    except ProcessLookupError:
                        pass
                    child.wait()
                    raise
                if child.returncode:
                    raise RuntimeError(step+' failed\n'+data[-1600:])
            record['status']='passed'
            return data
        finally:
            record['seconds']=round(time.monotonic()-started,3)
            if record['status']=='running':
                record['status']='interrupted'

    def inspect(self, apk, directory, plan):
        def read(name, exe, *args):
            output=self.run(name,TOOLS/exe,*args,apk,cwd=directory,tool='card.inspect')
            (directory/(name+'.txt')).write_text(output)
            return output
        read('alignment','zipalign','-c','4')
        cert=read('signature','apksigner','verify','--verbose','--print-certs')
        identifier=re.search(r'certificate SHA-256 digest: ([a-f0-9]{64})',cert)
        manifest=read('manifest','aapt2','dump','xmltree','--file','AndroidManifest.xml')
        resources=read('resources','aapt2','dump','resources')
        classes=read('dex','dexdump','-l','xml')
        if not identifier or PACKAGE not in manifest or plan.greeting.strip() not in resources or (
                'ff'+plan.accent[1:].lower()) not in resources.lower():
            raise ValueError('Compiled resource or package validation failed')
        api=ET.fromstring(classes)
        if api.find('.//class[@name="CardActivity"]/method[@name="onCreate"]') is None:
            raise ValueError('Sample entry point missing')
        with zipfile.ZipFile(apk) as z:
            if z.testzip() or not {'AndroidManifest.xml','resources.arsc','classes.dex'}<=set(z.namelist()):
                raise ValueError('Incomplete APK')
        return dict(apk=str(apk.relative_to(self.path)),sha256=digest(apk),signer=identifier.group(1),
                    bytes=apk.stat().st_size,values=asdict(plan))

    def build(self, source, target, plan):
        target.mkdir()
        with tempfile.TemporaryDirectory(dir=self.path) as temp:
            d=Path(temp)
            def run(label,*args):
                self.run(label,*args,cwd=d)
            run('compile resources',TOOLS/'aapt2','compile','--dir',source/'res','-o','resources.zip')
            run('link resources',TOOLS/'aapt2','link','-I',ANDROID,'--manifest',source/'AndroidManifest.xml',
                '--java','generated','-o','base.apk','resources.zip')
            run('compile trusted Java','java','-jar',ECJ,'-8','-proc:none','-bootclasspath',
                str(ANDROID)+':'+str(TOOLS/'core-lambda-stubs.jar'),'-d','classes',
                source/'CardActivity.java',d/'generated/com/blacklabs/studiocard/R.java')
            with zipfile.ZipFile(d/'input.jar','w') as jar:
                for f in sorted((d/'classes').rglob('*.class')):
                    jar.write(f,f.relative_to(d/'classes'))
            run('compile DEX',TOOLS/'d8','--min-api','26','--lib',ANDROID,'--output',d,'input.jar')
            with zipfile.ZipFile(d/'base.apk','a') as z:
                z.write(d/'classes.dex','classes.dex')
            run('align',TOOLS/'zipalign','4','base.apk','aligned.apk')
            apk=target/'StudioCard.apk'
            run('debug sign',TOOLS/'apksigner','sign','--ks',KEY,'--ks-pass','pass:android',
                '--key-pass','pass:android','--out',apk,'aligned.apk')
            return self.inspect(apk,target,plan)

    def execute(self, plan, approved):
        report=dict(operation=self.id,project=PACKAGE,environment='local Linux SDK 35',
                    events=self.events,artifacts=[],status='failed',errors=[])
        try:
            plan.validate()
            if not approved:
                raise PermissionError('Review the plan and pass --approve to build the sample')
            deps=missing(REGISTRY[plan.tool])
            if deps:
                raise FileNotFoundError('Missing dependencies: '+', '.join(deps))
            before=Plan('Welcome to Studio','#006C63')
            if plan==before:
                raise ValueError('Choose a change before starting a build')
            with tempfile.TemporaryDirectory(dir=self.path) as workspace:
                staged=Path(workspace)
                original=self.build(SAMPLE,staged/'original',before)
                work=staged/'source'
                shutil.copytree(SAMPLE,work)
                xml=work/'res/values/card.xml'
                tree=ET.parse(xml)
                tree.find('string').text=plan.greeting
                tree.find('color').text=plan.accent
                tree.write(xml,encoding='utf-8')
                ET.parse(xml)
                modified=self.build(work,staged/'modified',plan)
                if original['signer']!=modified['signer'] or original['sha256']==modified['sha256']:
                    raise ValueError('Expected distinct builds with the same debug signer')
                for item in (original,modified):
                    item['apk']='verified/'+str(Path(item['apk']).relative_to(staged.name))
                staged.rename(self.path/'verified')
                report.update(status='verified',artifacts=[original,modified],modified=['res/values/card.xml'])
        except (Exception,KeyboardInterrupt) as error:
            report.update(status='cancelled' if isinstance(error,KeyboardInterrupt) else 'failed',
                          errors=[str(error) or 'Cancelled'])
        finally:
            report['seconds']=round(time.monotonic()-self.start,3)
            (self.path/'result.json').write_text(json.dumps(report,indent=2))
        return report

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--plan',type=Path,default=ROOT/'engineering/change.json')
    parser.add_argument('--approve',action='store_true')
    parser.add_argument('--check',action='store_true')
    args=parser.parse_args()
    if args.check:
        print(json.dumps({k:dict(missing=missing(t),permission=t.permission,output=t.output) for k,t in REGISTRY.items()}))
        return
    if args.plan.stat().st_size>4096:
        raise ValueError('Plan too large')
    plan=Plan(**json.loads(args.plan.read_text())).validate()
    print(json.dumps(asdict(plan),ensure_ascii=False),flush=True)
    def cancel(*_):
        raise KeyboardInterrupt()
    signal.signal(signal.SIGTERM,cancel)
    job=Job(ROOT/'out/jobs')
    report=job.execute(plan,args.approve)
    print(job.path/'result.json')
    if report['status']!='verified':
        sys.exit(report['errors'][0])

if __name__=='__main__':
    main()
