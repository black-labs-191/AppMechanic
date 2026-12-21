"""Strict, read-only DEX header and table inspection, including multidex."""
import struct
import zipfile
from .archive import ApkError, validate

FIELDS = ("stringIds", "typeIds", "protoIds", "fieldIds", "methodIds", "classDefs")
def parse_header(data, filename):
    if len(data) < 112 or data[:4] != b"dex\\n" or data[7] != 0:
        raise ApkError("Invalid DEX magic: " + filename)
    version = data[4:7].decode("ascii", "replace")
    if not version.isdigit():
        raise ApkError("Invalid DEX version: " + filename)
    file_size, header_size, endian = struct.unpack_from("<III", data, 32)
    if file_size != len(data) or header_size != 112 or endian != 0x12345678:
        raise ApkError("Invalid DEX header sizes/endian: " + filename)
    result = {"file": filename, "version": version, "bytes": file_size}
    for i, key in enumerate(FIELDS):
        size, offset = struct.unpack_from("<II", data, 56 + i * 8)
        stride = (4, 4, 12, 8, 8, 32)[i]
        if (size and (offset < header_size or offset + size * stride > file_size)) or (not size and offset):
            raise ApkError("Invalid DEX table: " + key)
        result[key] = size
    return result

def inspect_dex(apk):
    summary = validate(apk)
    with zipfile.ZipFile(apk) as z:
        return [parse_header(z.read(name), name) for name in summary["dexFiles"]]
