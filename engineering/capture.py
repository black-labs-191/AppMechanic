"""Resolve a foreground UI Automator snapshot to unique source XML bindings."""
import base64
import json
import re
import struct
import xml.etree.ElementTree as ET
from engineering.project import Project


def mapped_catalog(project, hierarchy, png):
    if not png.startswith(b'\x89PNG\r\n\x1a\n') or png[12:16]!=b'IHDR':
        raise ValueError('Invalid emulator screenshot')
    width,height=struct.unpack('>II',png[16:24])
    if not width or not height or width*height>12000000:
        raise ValueError('Unsupported emulator resolution')
    catalog=project.catalog()
    resources={'@'+r['kind']+'/'+r['name']:i for i,r in enumerate(catalog['resources'])}
    bindings={}
    for screen,layout in enumerate(catalog['screens']):
        for node in layout['nodes']:
            attrs=node['attrs']
            ref=re.fullmatch(r'@\+?id/(\w+)',attrs.get('id',''))
            if ref:
                keys=('text','hint','contentDescription','textColor','backgroundTint','background')
                values=[resources[attrs[k]] for k in keys if attrs.get(k) in resources]
                bindings.setdefault(ref[1],[]).append((screen,values))
    areas=[]
    for node in ET.fromstring(hierarchy).iter('node'):
        if node.get('package')!=project.package:
            continue
        prefix=project.package+':id/'
        identifier=node.get('resource-id','')
        if not identifier.startswith(prefix):
            continue
        name=identifier[len(prefix):]
        matches=bindings.get(name,[])
        box=re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]',node.get('bounds',''))
        if not box or len(matches)!=1 or not matches[0][1]:
            continue
        x,y,right,bottom=map(int,box.groups())
        if 0<=x<right<=width and 0<=y<bottom<=height:
            screen,values=matches[0]
            areas.append(dict(name=name,screen=screen,values=values,box=[x,y,right,bottom]))
    catalog['capture']=dict(width=width,height=height,areas=areas,png=base64.b64encode(png).decode('ascii'))
    return catalog


def save_capture(source, folder, hierarchy, png):
    data=mapped_catalog(Project(source),hierarchy,png)
    content=json.dumps(data,separators=(',',':')).encode()
    if len(content)>1048576:
        print('Capture exceeds the editor limit of 1 MiB. Raw evidence retained.')
        return
    (folder/'capture.json').write_bytes(content)
    print('Mapped %d controls to unique XML IDs.' % len(data['capture']['areas']))
