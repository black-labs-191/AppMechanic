"""Bounds-checked Android binary XML and resource-table inspection."""
import struct
import zipfile
from .archive import ApkError, validate

def u16(data, at):
    if at < 0 or at + 2 > len(data): raise ApkError("Truncated binary structure")
    return struct.unpack_from("<H", data, at)[0]

def u32(data, at):
    if at < 0 or at + 4 > len(data): raise ApkError("Truncated binary structure")
    return struct.unpack_from("<I", data, at)[0]

def chunks(data, start=0, end=None):
    end = len(data) if end is None else end
    at = start
    while at < end:
        if at + 8 > end: raise ApkError("Truncated Android chunk")
        kind, header, size = struct.unpack_from("<HHI", data, at)
        if header < 8 or size < header or at + size > end:
            raise ApkError("Invalid Android chunk boundary")
        yield kind, at, header, size
        at += size
    if at != end: raise ApkError("Misaligned Android chunk")

def length8(data, at, limit):
    if at >= limit: raise ApkError("Truncated UTF-8 length")
    first = data[at]
    at += 1
    if first & 128:
        if at >= limit: raise ApkError("Truncated UTF-8 length")
        return ((first & 127) << 8) | data[at], at + 1
    return first, at

def length16(data, at, limit):
    if at + 2 > limit: raise ApkError("Truncated UTF-16 length")
    first = u16(data, at)
    at += 2
    if first & 0x8000:
        if at + 2 > limit: raise ApkError("Truncated UTF-16 length")
        return ((first & 0x7fff) << 16) | u16(data, at), at + 2
    return first, at

def strings(data, offset, header, size):
    count = u32(data, offset + 8)
    flags = u32(data, offset + 16)
    begin = u32(data, offset + 20)
    if count > 100000 or header < 28 + count * 4 or begin < header or begin >= size:
        raise ApkError("Invalid Android string pool")
    end = offset + size
    result = []
    for i in range(count):
        pos = offset + begin + u32(data, offset + 28 + 4 * i)
        if not offset + header <= pos < end: raise ApkError("Invalid string offset")
        if flags & 256:
            _, pos = length8(data, pos, end)
            byte_count, pos = length8(data, pos, end)
            if pos + byte_count >= end or data[pos + byte_count] != 0:
                raise ApkError("Invalid UTF-8 string")
            value = data[pos:pos + byte_count].decode("utf-8")
        else:
            units, pos = length16(data, pos, end)
            if pos + units * 2 + 2 > end or u16(data, pos + units * 2):
                raise ApkError("Invalid UTF-16 string")
            value = data[pos:pos + units * 2].decode("utf-16le")
        result.append(value)
    return result

def inspect_manifest(data):
    if len(data) < 8 or u16(data, 0) != 3 or u16(data, 2) != 8 or u32(data, 4) != len(data):
        raise ApkError("Invalid binary AndroidManifest.xml")
    pool, elements, attributes = [], [], []
    for kind, pos, header, size in chunks(data, 8):
        if kind == 1:
            pool = strings(data, pos, header, size)
        elif kind == 0x102:
            if header < 36: raise ApkError("Invalid XML start element")
            index = u32(data, pos + 20)
            if index >= len(pool): raise ApkError("Invalid XML element name")
            elements.append(pool[index])
            attr_start, attr_size, count = (u16(data, pos + n) for n in (24, 26, 28))
            if attr_size < 20 or count > 4096 or 16 + attr_start + count * attr_size > size:
                raise ApkError("Invalid XML attributes")
            for i in range(count):
                at = pos + 16 + attr_start + i * attr_size
                key, raw = u32(data, at + 4), u32(data, at + 8)
                if key >= len(pool): raise ApkError("Invalid XML attribute name")
                dtype, value = data[at + 15], u32(data, at + 16)
                if raw != 0xffffffff and raw >= len(pool): raise ApkError("Invalid raw string index")
                if dtype == 3 and value >= len(pool): raise ApkError("Invalid typed string index")
                display = (pool[raw] if raw != 0xffffffff else pool[value] if dtype == 3
                           else "true" if dtype == 18 and value else "false" if dtype == 18
                           else "0x%08x" % value)
                attributes.append({"element": pool[index], "name": pool[key], "value": display})
    if not pool or not elements or elements[0] != "manifest":
        raise ApkError("Missing binary manifest root")
    return {"elements": elements, "attributes": attributes, "stringCount": len(pool)}

def inspect_arsc(data):
    if len(data) < 12 or u16(data, 0) != 2 or u16(data, 2) < 12 or u32(data, 4) != len(data):
        raise ApkError("Invalid resources.arsc")
    header = u16(data, 2)
    package_count = u32(data, 8)
    packages, pools = [], []
    for kind, pos, subheader, size in chunks(data, header):
        if kind == 1:
            pools.append({"strings": len(strings(data, pos, subheader, size))})
        elif kind == 0x200:
            if subheader < 284: raise ApkError("Invalid resource package header")
            identifier = u32(data, pos + 8)
            raw = data[pos + 12:pos + 268]
            name = raw.decode("utf-16le").split(chr(0), 1)[0]
            type_offset, key_offset = u32(data, pos + 268), u32(data, pos + 276)
            if type_offset >= size or key_offset >= size:
                raise ApkError("Resource package string pools outside bounds")
            packages.append({"id": identifier, "name": name, "bytes": size})
    if len(packages) != package_count:
        raise ApkError("Resource package count mismatch")
    return {"packageCount": package_count, "packages": packages, "globalPools": pools}

def inspect_binary(apk):
    validate(apk)
    with zipfile.ZipFile(apk) as z:
        manifest = inspect_manifest(z.read("AndroidManifest.xml"))
        table = inspect_arsc(z.read("resources.arsc")) if "resources.arsc" in z.namelist() else None
    return {"manifest": manifest, "resourcesArsc": table}
