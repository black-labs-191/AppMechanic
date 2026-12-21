"""Bounded Android binary XML and resource-table structural inspection."""
import struct
import zipfile
from .archive import ApkError, validate

def u16(data, offset):
    if offset + 2 > len(data): raise ApkError("Truncated binary structure")
    return struct.unpack_from("<H", data, offset)[0]

def u32(data, offset):
    if offset + 4 > len(data): raise ApkError("Truncated binary structure")
    return struct.unpack_from("<I", data, offset)[0]

def chunks(data, start=0, end=None):
    end = len(data) if end is None else end
    cursor = start
    while cursor < end:
        if cursor + 8 > end: raise ApkError("Truncated Android chunk")
        kind, header, size = struct.unpack_from("<HHI", data, cursor)
        if header < 8 or size < header or cursor + size > end:
            raise ApkError("Invalid Android chunk boundary")
        yield kind, cursor, header, size
        cursor += size
    if cursor != end: raise ApkError("Misaligned Android chunk")

def read_length8(data, offset):
    a = data[offset]
    if a & 128: return ((a & 127) << 8) | data[offset + 1], offset + 2
    return a, offset + 1

def read_length16(data, offset):
    a = u16(data, offset)
    if a & 0x8000: return ((a & 0x7fff) << 16) | u16(data, offset + 2), offset + 4
    return a, offset + 2

def strings(data, offset, header, size):
    count = u32(data, offset + 8)
    flags = u32(data, offset + 16)
    begin = u32(data, offset + 20)
    if count > 1000000 or header < 28 or 28 + count * 4 > header:
        raise ApkError("Invalid Android string pool")
    result = []
    for i in range(count):
        relative = u32(data, offset + 28 + i * 4)
        pos = offset + begin + relative
        if not offset + header <= pos < offset + size:
            raise ApkError("String offset outside pool")
        if flags & 256:
            _, pos = read_length8(data, pos)
            length, pos = read_length8(data, pos)
            if pos + length + 1 > offset + size or data[pos + length] != 0:
                raise ApkError("Invalid UTF-8 pool string")
            value = data[pos:pos + length].decode("utf-8")
        else:
            length, pos = read_length16(data, pos)
            if pos + length * 2 + 2 > offset + size or u16(data, pos + length * 2):
                raise ApkError("Invalid UTF-16 pool string")
            value = data[pos:pos + length * 2].decode("utf-16le")
        result.append(value)
    return result

def inspect_manifest(data):
    if u16(data, 0) != 3 or u16(data, 2) != 8 or u32(data, 4) != len(data):
        raise ApkError("Invalid binary AndroidManifest.xml")
    pool = []
    elements = []
    attributes = []
    for kind, pos, header, size in list(chunks(data))[1:]:
        if kind == 1:
            pool = strings(data, pos, header, size)
        elif kind == 0x102:
            if header < 36: raise ApkError("Invalid XML start element")
            index = u32(data, pos + 20)
            if index >= len(pool): raise ApkError("Invalid XML element name")
            elements.append(pool[index])
            attr_start = u16(data, pos + 24)
            attr_size = u16(data, pos + 26)
            count = u16(data, pos + 28)
            if attr_size < 20 or count > 4096 or 16 + attr_start + count * attr_size > size:
                raise ApkError("Invalid XML attributes")
            for i in range(count):
                at = pos + 16 + attr_start + i * attr_size
                key = u32(data, at + 4)
                if key >= len(pool): raise ApkError("Invalid XML attribute name")
                raw = u32(data, at + 8)
                dtype = data[at + 15]
                value = u32(data, at + 16)
                attributes.append({"element": pool[index], "name": pool[key],
                                   "value": pool[raw] if raw != 0xffffffff and raw < len(pool) else
                                   pool[value] if dtype == 3 and value < len(pool) else
                                   "0x%08x" % value})
    if not pool or not elements or elements[0] != "manifest":
        raise ApkError("Missing binary manifest root")
    return {"elements": elements, "attributes": attributes, "stringCount": len(pool)}

def inspect_arsc(data):
    if u16(data, 0) != 2 or u16(data, 2) < 12 or u32(data, 4) != len(data):
        raise ApkError("Invalid resources.arsc")
    package_count = u32(data, 8)
    packages = []
    pools = []
    for kind, pos, header, size in list(chunks(data))[1:]:
        if kind == 1:
            pools.append({"strings": len(strings(data, pos, header, size))})
        elif kind == 0x200:
            if header < 284: raise ApkError("Invalid resource package header")
            identifier = u32(data, pos + 8)
            raw = data[pos + 12:pos + 268]
            name = raw.decode("utf-16le").split(chr(0), 1)[0]
            packages.append({"id": identifier, "name": name, "bytes": size})
    if len(packages) != package_count:
        raise ApkError("Resource package count mismatch")
    return {"packageCount": package_count, "packages": packages, "globalPools": pools}

def inspect_binary(apk):
    validate(apk)
    with zipfile.ZipFile(apk) as z:
        manifest = inspect_manifest(z.read("AndroidManifest.xml"))
        resources = inspect_arsc(z.read("resources.arsc")) if "resources.arsc" in z.namelist() else None
    return {"manifest": manifest, "resourcesArsc": resources}
