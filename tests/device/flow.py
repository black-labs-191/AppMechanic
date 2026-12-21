"""Interact with the application built using the emulator's Android Keystore."""
import os
from pathlib import Path
import re
import subprocess
import sys
import time
from xml.etree import ElementTree as ET

assert os.environ["ANDROID_SERIAL"]=="emulator-5554"
out=Path(sys.argv[1])

def adb(*args):
    return subprocess.check_output(['adb',*args],timeout=25)

def find(label,step,tap=False):
    for attempt in range(4):
        time.sleep(2)
        try:
            adb('shell','uiautomator','dump','/sdcard/flow.xml')
            xml=adb('exec-out','cat','/sdcard/flow.xml')
            (out/(step+'.xml')).write_bytes(xml)
            for node in ET.fromstring(xml).iter('node'):
                if node.get('package')=='studio.local.fieldnotes' and node.get('text')==label:
                    (out/(step+'.png')).write_bytes(adb('exec-out','screencap','-p'))
                    if tap:
                        l,t,r,b=map(int,re.findall(r'\d+',node.get('bounds')))
                        adb('shell','input','tap',str((l+r)//2),str((t+b)//2))
                    print('Found',label,flush=True)
                    return
        except (subprocess.CalledProcessError,ET.ParseError):
            continue
    raise AssertionError('Missing '+label)

find('Preferences','flow-home',True)
find('Add one','flow-options',True)
find('Add one · 1','flow-counted')
