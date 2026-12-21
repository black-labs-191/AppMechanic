"""Bounded single-module Android source inputs. No project scripts or plugins are run."""
from dataclasses import asdict, dataclass
import hashlib
import json
from pathlib import Path
import re
import shutil
import xml.etree.ElementTree as ET

ANDROID = '{http://schemas.android.com/apk/res/android}'
PACKAGE = re.compile(r'[A-Za-z]\w*(?:\.[A-Za-z]\w*)+', re.ASCII)


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def tree_id(root):
    files = {}
    size = 0
    for f in root.rglob('*'):
        if f.is_symlink() or not (f.is_dir() or f.is_file()):
            raise ValueError('Links and special files are unsupported')
        if f.is_file():
            size += f.stat().st_size
            if size > 64 << 20 or len(files) >= 4096:
                raise ValueError('Source exceeds 64 MiB or 4096 files')
            files[f.relative_to(root).as_posix()] = digest(f)
    return hashlib.sha256(json.dumps(files, sort_keys=True).encode()).hexdigest()


def xml(path):
    text = path.read_text('utf-8')
    if '<!DOCTYPE' in text or '<!ENTITY' in text:
        raise ValueError('DTD declarations are unsupported')
    return ET.fromstring(text, parser=ET.XMLParser(target=ET.TreeBuilder(insert_comments=True)))


def simple(kind, value):
    if not isinstance(value, str):
        return False
    if kind == 'color':
        return bool(re.fullmatch(r'#[a-fA-F0-9]{6}', value))
    return (kind == 'string' and 0 < len(value) <= 256 and value == value.strip()
            and not value.startswith(('@','?')) and '  ' not in value
            and value.isprintable() and not any(c in value for c in "'\"\\%"))


@dataclass(frozen=True)
class Change:
    file: str
    kind: str
    name: str
    before: str
    after: str

    @property
    def key(self):
        return (self.file, self.kind, self.name)


@dataclass(frozen=True)
class ResourcePlan:
    project: str
    revision: str
    changes: tuple[Change, ...]
    tool: str = 'resources.build'

    @classmethod
    def parse(cls, data):
        if set(data) != {'tool', 'project', 'revision', 'changes'} or data['tool'] != 'resources.build':
            raise ValueError('Expected resources.build')
        changes = data['changes']
        if not isinstance(changes, list) or not 1 <= len(changes) <= 64:
            raise ValueError('Choose 1–64 edits')
        return cls(data['project'], data['revision'], tuple(Change(**item) for item in changes))


def resolve(source):
    for root in (source, source/'app/src/main', source/'src/main'):
        if (root/'AndroidManifest.xml').is_file():
            return root.resolve()
    raise ValueError('Select a source module containing AndroidManifest.xml')


class Project:
    def __init__(self, source):
        self.root = resolve(source)
        self.revision = tree_id(self.root)
        manifest = xml(self.root/'AndroidManifest.xml')
        self.package = manifest.get('package','')
        if not PACKAGE.fullmatch(self.package):
            raise ValueError('Manifest needs an explicit package')
        sdk = manifest.find('uses-sdk')
        self.minimum = int(sdk.get(ANDROID+'minSdkVersion','0')) if sdk is not None else 0
        if not 21 <= self.minimum <= 35:
            raise ValueError('Explicit minSdkVersion 21–35 required')
        self.activities = []
        for node in manifest.findall('application/activity'):
            name = node.attrib[ANDROID+'name']
            self.activities.append(name if '.' in name and not name.startswith('.') else
                                   self.package + '.' + name.lstrip('.'))
        if not self.activities:
            raise ValueError('Declare at least one source activity')
        self.java = sorted(self.root.rglob('*.java'))
        self.kotlin = sorted(self.root.rglob('*.kt'))
        if not (self.java or self.kotlin) or not (self.root/'res').is_dir():
            raise ValueError('Expected Java or Kotlin sources and res/')
        self.values = {}
        for path in sorted(self.root.glob('res/values/*.xml')):
            for node in xml(path):
                key = (str(path.relative_to(self.root)), node.tag, node.get('name'))
                if not len(node) and key[2] and simple(node.tag, node.text):
                    if key in self.values:
                        raise ValueError('Duplicate resource')
                    self.values[key] = node.text

    def catalog(self):
        screens = []
        for path in sorted(self.root.glob('res/layout/*.xml')):
            nodes = []
            def walk(node, depth):
                if not isinstance(node.tag, str):
                    return
                attrs = {k.removeprefix(ANDROID):v for k,v in node.items() if k.startswith(ANDROID)}
                nodes.append(dict(tag=node.tag, depth=depth, attrs=attrs))
                for child in node:
                    walk(child, depth+1)
            walk(xml(path), 0)
            screens.append(dict(file=str(path.relative_to(self.root)), nodes=nodes))
        return dict(project=self.package, revision=self.revision, minSdk=self.minimum,
                    activities=self.activities, java=len(self.java), kotlin=len(self.kotlin), screens=screens,
                    resources=[dict(file=f, kind=k, name=n, before=v) for (f,k,n),v in self.values.items()])

    def validate(self, plan):
        if plan.tool != 'resources.build' or (plan.project, plan.revision) != (self.package, self.revision):
            raise ValueError('Project or source revision mismatch. Refresh the catalog.')
        if not 1 <= len(plan.changes) <= 64 or len({c.key for c in plan.changes}) != len(plan.changes):
            raise ValueError('Expected distinct edits')
        for c in plan.changes:
            if (c.key not in self.values or self.values[c.key] != c.before or c.before == c.after
                    or not simple(c.kind, c.after)):
                raise ValueError('Stale, unchanged or unsupported resource edit')

    def snapshot(self, target):
        shutil.copytree(self.root, target, symlinks=True)
        if tree_id(target) != self.revision:
            raise ValueError('Source changed during snapshot')

    def apply(self, plan, target):
        self.validate(plan)
        self.snapshot(target)
        for file in sorted({c.file for c in plan.changes}):
            path = target/file
            root = xml(path)
            for node in root:
                for c in plan.changes:
                    if c.key == (file, node.tag, node.get('name')):
                        node.text = c.after
            ET.ElementTree(root).write(path, encoding='utf-8')
        result = Project(target)
        if result.values != {**self.values, **{c.key:c.after for c in plan.changes}}:
            raise ValueError('Resource validation failed')
        return result
