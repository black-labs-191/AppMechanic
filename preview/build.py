"""Generate an interactive, network-independent single HTML file from a local build."""
import base64
import hashlib
import json
import re
import subprocess
from pathlib import Path

assets = Path('assets')
source = (assets/'index.html').read_text()
dest = Path('out/live')
dest.mkdir(exist_ok=True)
cp = 'out/test:.sdk/json-20250517.jar'
subprocess.run(['java','-jar','.sdk/ecj-3.39.0.jar','-8','-proc:none','-cp',cp,
                '-d','out/test','src/Archive.java','src/VisualIndex.java','preview/Sample.java'],check=True)
sample = subprocess.check_output(['java','-cp',cp,'com.blacklabs.appmechanic.Sample']).decode()

package = json.loads(sample)
import sys
sys.path.insert(0,str(Path.cwd()))
from engineering.project import Project
from engineering.manager import probe
package['catalogs'] = [Project(Path('engineering')/name).catalog() for name in ('fixtures/journal','fixtures/pulse','sample')]
package['tools'] = probe()
apk = Path("out/AppMechanic.apk")
certificate = subprocess.check_output([".sdk/android-15/apksigner","verify","--print-certs",str(apk)],text=True)
package["certificate"] = re.search(r'certificate SHA-256 digest: ([a-f0-9]{64})',certificate).group(1)
package["apk"] = base64.b64encode(apk.read_bytes()).decode()
sample = json.dumps(package, separators=(',',':'))

def uri(name, mime):
    data = base64.b64encode((assets/name).read_bytes()).decode()
    return 'data:'+mime+';base64,'+data

style = '\n'.join((assets/name).read_text() for name in ('style.css','workspace.css'))
style = style.replace('url(jakarta.ttf)','url('+uri('jakarta.ttf','font/ttf')+')')
scripts = [Path('preview/browser.js').read_text()]
scripts.extend((assets/name).read_text() for name in re.findall(r'<script src="([^"]+)"',source))
code = '\n;\n'.join(scripts).replace('src="layers.svg"','src="'+uri('layers.svg','image/svg+xml')+'"')
assert '</script' not in code.lower()
digest = base64.b64encode(hashlib.sha256(code.encode()).digest()).decode()
source = re.sub(r'<link rel="stylesheet".*?>|<script src=.*?</script>', '', source)
source = source.replace("script-src 'self' file:; font-src 'self' file:", "script-src 'sha256-"+digest+"'; font-src data:")
source = source.replace('</head>', '<style>'+style+'</style></head>')
source = source.replace('</body>', '<script type="application/json" id="packageData">'+sample.replace('<',r'\u003c')+'</script><script>'+code+'</script></body>')
(dest/'index.html').write_text(source)
