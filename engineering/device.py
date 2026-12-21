"""Run an explicitly approved, verified variant on a disposable local emulator."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
if not __package__:
    sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from engineering.android import TOOLS
from engineering.capture import save_capture
from engineering.project import digest, PACKAGE, tree_id


def run(job, serial, variant, expected, approved):
    if not approved:
        raise PermissionError('Installation changes emulator state. Review and approve first.')
    if not re.fullmatch(r'emulator-[0-9]+',serial) or variant not in ('original','modified'):
        raise ValueError('Choose a local emulator and a verified variant')
    report=json.loads((job/'result.json').read_text())
    if report['status']!='verified' or not PACKAGE.fullmatch(report['project']):
        raise ValueError('Expected verified source build')
    item=report['artifacts'][0 if variant=='original' else 1]
    apk=(job/item['apk']).resolve()
    if apk.parent!=(job/'verified'/variant).resolve() or digest(apk)!=item['sha256']:
        raise ValueError('Unexpected APK or checksum')
    source=job/'verified'/('backup' if variant=='original' else 'source')
    fingerprint=report.get('revision' if variant=='original' else 'editedRevision')
    if fingerprint and tree_id(source)!=fingerprint:
        raise ValueError('Source no longer matches this build')
    cert=subprocess.check_output([TOOLS/'apksigner','verify','--print-certs',apk],text=True,timeout=30)
    if 'certificate SHA-256 digest: '+item['signer'] not in cert:
        raise ValueError('Unexpected signer')
    badging=subprocess.check_output([TOOLS/'aapt2','dump','badging',apk],text=True,timeout=30)
    package=report['project']
    launch=re.search(r"launchable-activity: name='([A-Za-z0-9_.]+)'",badging)
    if not launch or not badging.startswith("package: name='"+package+"'"):
        raise ValueError('No supported launcher or package mismatch')
    def adb(*args):
        return subprocess.check_output(['adb','-s',serial,*args],timeout=40)
    if not any(adb('shell','getprop',prop).strip()==b'1' for prop in ('ro.kernel.qemu','ro.boot.qemu')):
        raise ValueError('Disposable emulator required')
    out=job/('session-'+variant+'-'+str(time.time_ns()))
    out.mkdir()
    if b'Success' not in adb('install','-r',apk):
        raise ValueError('Install failed')
    for n in range(3):
        start=adb('shell','am','start','-W','-S','-n',package+'/'+launch[1])
        (out/'launch.txt').write_bytes(start)
        time.sleep(2+n)
        try:
            adb('shell','uiautomator','dump','/sdcard/appmechanic-view.xml')
            xml=adb('exec-out','cat','/sdcard/appmechanic-view.xml')
            (out/'window.xml').write_bytes(xml)
            if any(node.get('package')==package and (not expected or node.get('text')==expected)
                   for node in ET.fromstring(xml).iter('node')):
                png=adb('exec-out','screencap','-p')
                if png.startswith(b'\x89PNG'):
                    (out/'screen.png').write_bytes(png)
                    save_capture(source,out,xml,png)
                    print('Confirmed',package,variant,expected,out,flush=True)
                    return out
        except (ET.ParseError,subprocess.CalledProcessError):
            continue
    raise RuntimeError('Could not confirm the expected running UI')


if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('job',type=Path)
    parser.add_argument('--serial',required=True)
    parser.add_argument('--variant',choices=['original','modified'],default='modified')
    parser.add_argument('--expect')
    parser.add_argument('--approve-install',action='store_true')
    args=parser.parse_args()
    run(args.job,args.serial,args.variant,args.expect,args.approve_install)
