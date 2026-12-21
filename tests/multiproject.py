"""End-to-end source operations on independent projects and failure isolation."""
from pathlib import Path
import json
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from engineering import worker
from engineering.project import Project, ResourcePlan, digest, tree_id
from engineering.manager import probe

FIXTURES = Path('engineering/fixtures')
OUT = Path('out/acceptance')


def command(*args):
    return subprocess.check_output([sys.executable,'engineering/worker.py',*args],text=True).strip().splitlines()[-1]


def plan(project, edits):
    changes = [dict(r,after=edits[r['name']]) for r in project.catalog()['resources'] if r['name'] in edits]
    return dict(tool='resources.build',project=project.package,revision=project.revision,changes=changes)


class Engineering(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.tempdir = Path(self.temp.name)
        self.source = self.tempdir/'src'
        shutil.copytree(worker.SAMPLE,self.source)
        self.project = Project(self.source)
        self.data = plan(self.project,{'greeting':'Edited'})

    def failed(self, *args):
        job = worker.Job(self.tempdir)
        before = tree_id(self.source)
        report = job.execute(*args)
        self.assertEqual(report['status'],'failed')
        self.assertTrue(report['errors'])
        self.assertFalse((job.path/'verified').exists())
        self.assertEqual(before,tree_id(self.source))
        return report

    def test_device_denials(self):
        from engineering.device import run
        with self.assertRaises(PermissionError):
            run(self.source,'emulator-5554','original','',False)
        with self.assertRaises(ValueError):
            run(self.source,'physical','modified','',True)

    def test_rejections(self):
        self.failed(ResourcePlan.parse(self.data),False,self.source)
        for values in [dict(file='../AndroidManifest.xml'),dict(before='wrong'),dict(after='@string/reference')]:
            changes = [dict(self.data['changes'][0],**values)]
            self.failed(ResourcePlan.parse(dict(self.data,changes=changes)),True,self.source)
        for values in [dict(revision='expired'),dict(project='wrong'),dict(changes=self.data['changes']*2)]:
            self.failed(ResourcePlan.parse(dict(self.data,**values)),True,self.source)
        with self.assertRaises(ValueError):
            ResourcePlan.parse(dict(self.data,tool='shell'))
        (self.source/'linked').symlink_to(worker.SAMPLE)
        with self.assertRaises(ValueError):
            Project(self.source)

    def test_failed_compiler_and_inputs(self):
        (self.source/'CardActivity.java').write_text('invalid source')
        invalid = Project(self.source)
        result = self.failed(ResourcePlan.parse(plan(invalid,{'greeting':'Hi'})),True,self.source)
        self.assertIn('compile Java failed',result['errors'][0])
        package = self.tempdir/'bad.apk'
        package.write_bytes(b'invalid')
        self.failed(None,False,package)
        with zipfile.ZipFile(package,'w') as z:
            z.writestr('AndroidManifest.xml','<manifest/>')
        self.failed(None,False,package)
        self.failed('elf.inspect',False,package)
        (self.source/'res/values/card.xml').write_text('<resources>')
        with self.assertRaises(worker.ET.ParseError):
            Project(self.source)

    def test_queued_cancellation(self):
        path=self.tempdir/'edit.json'
        worker.write(path,self.data)
        ticket=command('--enqueue','--source',self.source,'--plan',path,'--approve')
        command('--cancel',ticket)
        # Never drain unrelated user jobs during tests.
        folder=worker.lookup(ticket)
        jobs=self.tempdir/'queue'
        jobs.mkdir()
        shutil.move(folder,jobs/ticket)
        from unittest.mock import patch
        with patch.object(worker,'JOBS',jobs):
            worker.drain()
        self.assertEqual(json.loads((jobs/ticket/'result.json').read_text())['status'],'cancelled')

    def test_end_to_end(self):
        OUT.mkdir(parents=True,exist_ok=True)
        rows=probe()
        worker.write(OUT/'tools.json',rows)
        self.assertTrue(all(t['status']=='Detected' for t in rows if t['name']!='ADB'),rows)
        for name,edits in [('journal',dict(title='Travel notes',reminders='Morning reminders',ink='#5742B6')),
                           ('pulse',dict(title='Deep work',ink='#5742B6'))]:
            project = Project(FIXTURES/name)
            catalog = project.catalog()
            worker.write(OUT/(name+'-catalog.json'), dict(catalog,tools=rows))
            data=plan(project,edits)
            file=OUT/(name+'.json')
            # When present, require the actual visual editor export to match the selected source.
            export=Path('out')/(name+'-ui.json')
            if export.is_file():
                actual=json.loads(export.read_text())
                self.assertEqual(sorted(actual['changes'],key=lambda c:c['name']),
                                 sorted(data['changes'],key=lambda c:c['name']))
                data=actual
            worker.write(file,data)
            result=Path(command('--source',project.root,'--plan',file,'--approve'))
            report=json.loads(result.read_text())
            self.assertEqual(report['status'],'verified')
            self.assertEqual(len(report['artifacts']),2)
            self.assertEqual(tree_id(project.root),project.revision)
            folder=OUT/name
            if folder.exists():
                folder=OUT/(name+'-'+report['operation'])
            shutil.copytree(result.parent,folder)
            worker.write(OUT/(name+'-job.json'),str(folder))
            for item in report['artifacts']:
                apk=folder/item['apk']
                self.assertEqual(digest(apk),item['sha256'])
                subprocess.run(['.sdk/android-15/apksigner','verify',apk],check=True)
                subprocess.run(['.sdk/android-15/zipalign','-c','4',apk],check=True)
            actual=Project(folder/'verified/source').catalog()
            for r in actual['resources']:
                if r['name'] in edits:
                    self.assertEqual(r['before'],edits[r['name']])
            restored=self.tempdir/name
            command('--restore',report['operation'],'--to',restored)
            self.assertEqual(tree_id(restored),project.revision)
            with self.assertRaises(FileExistsError):
                worker.restore(folder,restored)
            (folder/'verified/backup'/'AndroidManifest.xml').write_text('broken')
            with self.assertRaises(ValueError):
                worker.restore(folder,self.tempdir/'damaged')
            shutil.copyfile(project.root/'AndroidManifest.xml',folder/'verified/backup/AndroidManifest.xml')
            if name=='journal':
                for label,args in [('analysis',['--analyze-build',report['operation']]),
                                   ('dex',['--inspect',apk,'--smali']),('elf',['--elf','.sdk/android-15/aapt2'])]:
                    evidence=Path(command(*args))
                    self.assertEqual(json.loads(evidence.read_text())['status'],'verified')
                    shutil.copytree(evidence.parent,folder/label)
                self.assertTrue(list((folder/'analysis/verified/recovered').rglob('SettingsActivity.java')))
                self.assertIn('Travel notes',(folder/'analysis/verified/decoded/res/values/strings.xml').read_text())
                self.assertTrue(list((folder/'dex/verified/listing').rglob('SettingsActivity.smali')))
                self.assertIn('Machine:',(folder/'elf/verified/elf.txt').read_text())
            print(name,report['operation'],item['sha256'],flush=True)


if __name__=='__main__':
    unittest.main(verbosity=2)
