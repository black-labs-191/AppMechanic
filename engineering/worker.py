"""Command line entry and persistent execution of approved Android operations."""
import argparse
from dataclasses import dataclass, asdict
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

import os
import fcntl
if not __package__:
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from engineering.android import ROOT, INSPECT, BUILD, STDLIB, build, inspect, SMALI, BAKSMALI
from engineering.project import Project, ResourcePlan, Change, digest, tree_id

JOBS = ROOT/'out/jobs'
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
    'resources.build': Tool('approve-debug-build', BUILD, 'two signed APKs, source, snapshot, evidence', 120),
    'apk.inspect': Tool('read-package', INSPECT, 'manifest, resources, DEX index, signer and alignment'),
    'build.analyze': Tool('read-own-build', INSPECT, 'decoded resources, reconstructed Java, unsigned AAB',120),
    'elf.inspect': Tool('read-binary', ('readelf',), 'ELF headers, sections and architecture'),
    'source.catalog': Tool('read-source', (), 'revision and bound resources'),
}
REGISTRY['card.build'] = REGISTRY['resources.build']
REGISTRY['card.inspect'] = REGISTRY['apk.inspect']


def missing(spec):
    return [str(p) for p in spec.dependencies if not (p.is_file() if isinstance(p,Path) else shutil.which(p))]


def write(path, data):
    temp = path.with_suffix('.tmp')
    temp.write_text(json.dumps(data,indent=2))
    temp.replace(path)


def legacy(plan, source):
    plan.validate()
    changes = []
    for kind, name, after in [('string','greeting',plan.greeting),('color','accent',plan.accent)]:
        key = ('res/values/card.xml',kind,name)
        if source.values[key] != after:
            changes.append(Change(*key, source.values[key], after))
    return ResourcePlan(plan.project, source.revision, tuple(changes))


class Job:
    def __init__(self, parent, existing=None):
        self.id = existing or uuid.uuid4().hex
        self.path = (parent/self.id).resolve()
        if not existing:
            self.path.mkdir(parents=True)
        self.report = dict(operation=self.id, environment='local Linux SDK 35', events=[],
                           artifacts=[], status='running', errors=[])

    def save(self):
        write(self.path/'result.json', self.report)

    def check_cancel(self):
        if (self.path/'cancel').exists():
            raise KeyboardInterrupt()

    def run(self, step, *args, cwd, tool='resources.build'):
        self.check_cancel()
        spec = REGISTRY[tool]
        started = time.monotonic()
        record = dict(step=step, tool=tool, permission=spec.permission, status='running')
        self.report['events'].append(record)
        self.save()
        print(json.dumps(record), flush=True)
        try:
            with tempfile.TemporaryFile() as log, subprocess.Popen(list(map(str,args)), cwd=cwd,
                    stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT, start_new_session=True) as child:
                try:
                    while child.poll() is None:
                        self.check_cancel()
                        if time.monotonic()-started > spec.timeout or log.tell() > 64 << 20:
                            raise TimeoutError(step+' exceeded time or output limit')
                        time.sleep(.08)
                except BaseException:
                    try:
                        os.killpg(child.pid,signal.SIGKILL)
                    except ProcessLookupError:
                        pass
                    raise
                log.seek(0)
                data = log.read(64 << 20).decode('utf8','replace')
                if child.returncode:
                    raise RuntimeError(step+' failed\n'+data[-1600:])
            record['status']='passed'
            return data
        finally:
            record['seconds']=round(time.monotonic()-started,3)
            if record['status']=='running':
                record['status']='interrupted'

    def compile(self, plan, approved, source, staged):
        if not approved:
            raise PermissionError('Review the plan and pass --approve')
        old = isinstance(plan, Plan)
        project = Project(source)
        if self.path.is_relative_to(project.root):
            raise ValueError('Source cannot contain the jobs directory')
        if old:
            plan = legacy(plan, project)
        project.validate(plan)
        self.report.update(project=project.package, revision=project.revision, plan=asdict(plan))
        deps = missing(REGISTRY[plan.tool])
        if project.kotlin and not STDLIB.is_file():
            deps.append('Kotlin compiler and stdlib (./setup.sh --engineering)')
        if deps:
            raise FileNotFoundError('Missing dependencies: '+', '.join(deps))
        project.snapshot(staged/'backup')
        before = Project(staged/'backup')
        after = before.apply(plan, staged/'source')
        keys = [c.key for c in plan.changes]
        filename = 'StudioCard.apk' if old else project.package+'.apk'
        original = build(self,before,staged/'original',filename,keys)
        modified = build(self,after,staged/'modified',filename,keys)
        if original['signer'] != modified['signer'] or original['sha256'] == modified['sha256']:
            raise ValueError('Expected distinct builds with the same debug signer')
        if tree_id(project.root) != project.revision:
            raise ValueError('Source changed during build')
        return dict(artifacts=[original,modified], editedRevision=after.revision, modified=sorted({c.file for c in plan.changes}))

    def execute(self, plan, approved, source=SAMPLE, disassemble=False):
        started = time.monotonic()
        try:
            self.check_cancel()
            with tempfile.TemporaryDirectory(dir=self.path) as workspace:
                staged=Path(workspace)
                if plan=='build.analyze':
                    from engineering.android import analyze_build
                    data = json.loads((source/'result.json').read_text())
                    if data['status']!='verified' or not data.get('artifacts'):
                        raise ValueError('Select a verified source build')
                    item = data['artifacts'][-1]
                    apk = source/item['apk']
                    if digest(apk)!=item['sha256']:
                        raise ValueError('Build hash mismatch')
                    result = analyze_build(self, apk, staged)
                    if result['project'] != data['project']:
                        raise ValueError('Decoded package mismatch')
                elif plan=='elf.inspect':
                    if not source.is_file() or source.stat().st_size>128 << 20:
                        raise ValueError('Expected a binary up to 128 MiB')
                    output = self.run('ELF headers', 'readelf','-h','-S','-W',source.resolve(),cwd=staged,tool=plan)
                    if 'ELF Header:' not in output:
                        raise ValueError('Invalid ELF')
                    (staged/'elf.txt').write_text(output)
                    result = dict(binarySha256=digest(source))
                elif plan is None:
                    apk = staged/'input.apk'
                    if not source.is_file() or source.stat().st_size > 128 << 20:
                        raise ValueError('Select a regular APK up to 128 MiB')
                    shutil.copyfile(source,apk)
                    info, _, _ = inspect(self, apk, staged)
                    result = dict(inspection=info, project=info['package'])
                    if disassemble:
                        with zipfile.ZipFile(apk) as z:
                            z.extract('classes.dex', staged)
                        self.run('disassemble primary DEX',*BAKSMALI,'d','classes.dex','-o','listing',cwd=staged,tool='dex.roundtrip')
                        self.run('assemble separate test DEX',*SMALI,'a','listing','-o','check.dex',cwd=staged,tool='dex.roundtrip')
                        for filename in ('classes.dex','check.dex'):
                            names = self.run('index '+filename,*BAKSMALI,'list','classes',filename,cwd=staged,tool='dex.roundtrip')
                            if filename == 'classes.dex':
                                expected=set(names.splitlines())
                            elif not expected or expected!=set(names.splitlines()):
                                raise ValueError('Smali class set changed')
                        result['smaliClasses']=len(expected)
                    apk.unlink()
                else:
                    result = self.compile(plan,approved,source,staged)
                self.check_cancel()
                staged.rename(self.path/'verified')
                self.report.update(status='verified',**result)
        except (Exception,KeyboardInterrupt) as error:
            self.report.update(status='cancelled' if isinstance(error,KeyboardInterrupt) else 'failed',
                               errors=[str(error) or 'Cancelled'])
        finally:
            self.report['seconds']=round(time.monotonic()-started,3)
            self.save()
        return self.report


REGISTRY['dex.roundtrip'] = Tool('read-package', ('java',), 'primary DEX listing and class-set check')


def lookup(identifier):
    if not re.fullmatch('[a-f0-9]{32}',identifier) or not (JOBS/identifier).is_dir():
        raise ValueError('Unknown job')
    return JOBS/identifier


def restore(path, destination):
    report = json.loads((path/'result.json').read_text())
    backup = path/'verified/backup'
    if report['status']!='verified' or tree_id(backup)!=report['revision']:
        raise ValueError('Missing or damaged source backup')
    if destination.resolve().is_relative_to(backup.resolve()):
        raise ValueError('Choose a new destination outside the backup')
    Project(backup).snapshot(destination)


def drain():
    # Per-job process lock. An interrupted running job is recorded, never auto-replayed.
    for ticket in sorted(JOBS.glob('*/ticket.json'),key=lambda f:f.stat().st_mtime_ns):
        with ticket.open() as f:
            try:
                fcntl.flock(f,fcntl.LOCK_EX|fcntl.LOCK_NB)
            except BlockingIOError:
                continue
            job = Job(JOBS,ticket.parent.name)
            status = json.loads((job.path/'result.json').read_text())['status']
            if status=='running':
                job.report.update(status='failed', errors=['Previous worker interrupted. Review and submit again.'])
                job.save()
            elif status=='queued':
                data = json.load(f)
                job.execute(ResourcePlan.parse(data['plan']),True,Path(data['source']))
                print(job.path/'result.json')
                if job.report['status']=='cancelled':
                    continue


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--source',type=Path)
    parser.add_argument('--plan',type=Path)
    parser.add_argument('--approve',action='store_true')
    parser.add_argument('--smali',action='store_true')
    parser.add_argument('--to',type=Path)
    commands = parser.add_mutually_exclusive_group()
    for flag in ('check','catalog','enqueue','drain','history','tools'):
        commands.add_argument('--'+flag,action='store_true')
    commands.add_argument('--inspect',type=Path)
    commands.add_argument('--analyze-build')
    commands.add_argument('--elf',type=Path)
    commands.add_argument('--cancel')
    commands.add_argument('--restore')
    args=parser.parse_args()
    def cancel(*_):
        raise KeyboardInterrupt()
    signal.signal(signal.SIGTERM,cancel)
    if args.check:
        print(json.dumps({k:dict(missing=missing(t),permission=t.permission,output=t.output) for k,t in REGISTRY.items()}))
        return
    if args.tools or args.catalog:
        if args.catalog and not args.source:
            raise ValueError('--catalog requires --source')
        from engineering.manager import probe
        result = Project(args.source).catalog() if args.catalog and args.source else {}
        result['tools']=probe()
        print(json.dumps(result,indent=2))
        return
    if args.history:
        for file in sorted(JOBS.glob('*/result.json'),key=lambda f:f.stat().st_mtime_ns):
            data=json.loads(file.read_text())
            print(json.dumps({key:data.get(key) for key in ('operation','project','status','seconds','errors')}))
        return
    if args.restore:
        if not args.to:
            raise ValueError('Specify a new --to directory')
        restore(lookup(args.restore),args.to)
        print(args.to)
        return
    if args.cancel:
        path=lookup(args.cancel)
        if json.loads((path/'result.json').read_text())['status'] not in ('queued','running'):
            raise ValueError('Job already finished')
        (path/'cancel').touch()
        print('Cancellation requested',args.cancel)
        return
    if args.drain:
        return drain()
    if args.smali and not args.inspect:
        raise ValueError('--smali requires --inspect')
    if args.source and not args.plan:
        raise ValueError('Review a --plan for this module or generate its --catalog')
    plan=None
    source=args.inspect
    if args.analyze_build:
        plan, source = 'build.analyze', lookup(args.analyze_build)
    elif args.elf:
        plan, source = 'elf.inspect', args.elf
    elif not args.inspect:
        file=args.plan or ROOT/'engineering/change.json'
        if file.stat().st_size>131072:
            raise ValueError('Plan too large')
        data=json.loads(file.read_text())
        if args.source:
            project=Project(args.source)
            plan=ResourcePlan.parse(data)
            project.validate(plan)
            source=project.root
        else:
            plan=Plan(**data).validate()
            source=SAMPLE
        print(json.dumps(asdict(plan),ensure_ascii=False),flush=True)
    if args.enqueue:
        if not args.approve or not args.source:
            raise PermissionError('Queue requires --source and explicit --approve')
        job=Job(JOBS)
        job.report.update(status='queued', project=plan.project)
        job.save()
        write(job.path/'ticket.json',dict(source=str(source),plan=asdict(plan)))
        print(job.id)
        return
    job=Job(JOBS)
    report=job.execute(plan,args.approve,source,args.smali)
    print(job.path/'result.json')
    if report['status']!='verified':
        sys.exit(report['errors'][0])


if __name__=='__main__':
    try:
        main()
    except (ValueError, OSError, TypeError, ET.ParseError) as error:
        sys.exit(str(error))
