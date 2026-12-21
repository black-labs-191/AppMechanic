"""Operate only the disposable emulator's own Studio Card fixture in Android Files."""
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

out=Path(sys.argv[1])
assert os.environ['ANDROID_SERIAL']=='emulator-5554'

def shell(*args):
    return subprocess.run(['adb','shell',*map(str,args)],timeout=12,capture_output=True,text=True).stdout

def tap(node):
    x,y,r,b=map(int,re.findall(r'[0-9]+',node.get('bounds')))
    print('Tap',node.get('resource-id'),node.get('bounds'),node.get('enabled'),flush=True)
    shell('input','tap',(x+r)//2,(y+b)//2)

limit=time.monotonic()+80
taps=0
while time.monotonic()<limit and Path('/proc',sys.argv[2]).exists():
    time.sleep(1)
    if 'documentsui' not in shell('dumpsys','window','windows').split('mCurrentFocus=')[-1].split('\n')[0]:
        # Some API levels omit mCurrentFocus in the windows subsection.
        if 'documentsui' not in shell('dumpsys','activity','activities').split('topResumedActivity=')[-1].split('\n')[0]:
            continue
    try:
        shell('uiautomator','dump','/sdcard/picker.xml')
        text=shell('cat','/sdcard/picker.xml')
        tree=ET.fromstring(text)
    except (ET.ParseError,subprocess.TimeoutExpired):
        continue
    (out/'picker.xml').write_text(text)
    nodes=[n for n in tree.iter('node') if 'documentsui' in n.get('package','')]
    labels=[n for n in nodes if n.get('text','').startswith('StudioCard')]
    if not labels:
        print('File not visible',[(n.get('text'),n.get('content-desc')) for n in nodes if n.get('text')][:6],flush=True)
        continue
    if taps==1:
        switch=next((n for n in nodes if n.get('content-desc')=='List view'),None)
        if switch is not None:
            tap(switch)
            taps+=1
            continue
    tap(labels[0])
    taps+=1
    if taps>=3:
        shell('input','keyevent','KEYCODE_ENTER')
    time.sleep(1)
