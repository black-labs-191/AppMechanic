"""Exercise registry denials, cancellation, invalid plans and transactional publication."""
import json
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from engineering.worker import Job,Plan,SAMPLE,REGISTRY,missing,digest

class WorkerTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.job=Job(Path(self.temp.name))
        self.original=digest(SAMPLE/'res/values/card.xml')

    def tearDown(self):
        self.assertEqual(digest(SAMPLE/'res/values/card.xml'),self.original)

    def test_permissions(self):
        result=self.job.execute(Plan('Card','#123456'),False)
        self.assertEqual((result['status'],result['events'],result['artifacts']),('failed',[],[]))

    def test_unknown_inputs(self):
        for plan in [Plan('Card','#111111',tool='shell'),Plan('Card','#111111',project='other'),
                     Plan('Card','invalid'),Plan('<x/>','#111111'),Plan(' ','#111111')]:
            with self.assertRaises(ValueError):
                plan.validate()
        for spec in REGISTRY.values():
            self.assertEqual(missing(spec),[])

    def test_cancel_and_cleanup(self):
        child=subprocess.Popen([sys.executable,'engineering/worker.py','--approve'],stdout=subprocess.PIPE,text=True)
        try:
            child.stdout.readline()
            event=json.loads(child.stdout.readline())
            self.assertEqual(event['step'],'compile resources')
            child.send_signal(signal.SIGTERM)
            output,_=child.communicate(timeout=30)
            result=Path(output.splitlines()[-1])
            self.assertEqual(json.loads(result.read_text())['status'],'cancelled')
            self.assertEqual(list(result.parent.iterdir()),[result])
        finally:
            if child.poll() is None:
                child.kill()
                child.wait()

if __name__=='__main__':
    unittest.main()
