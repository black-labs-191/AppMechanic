"""Read-only multidex structural analysis with header and identifier bounds."""
import hashlib
import struct
import zipfile
from .archive import ApkError, validate

FIELDS = ("stringIds", "typeIds", "protoIds", "fieldIds", "methodIds", "classDefs")
STRIDES = (4, 4, 12, 8, 8, 32)

def parse_header(data, filename):
    if len(data) < 112 or data[:4] != bytes((100, 101, 120, 10)) or data[7] != 0:
        raise ApkError("Invalid DEX magic: " + filename)
    version = data[4:7].decode("ascii", "replace")
    if not version.isdigit(): raise ApkError("Invalid DEX version: " + filename)
    file_size, header_size, endian = struct.unpack_from("<III", data, 32)
    if file_size != len(data) or header_size != 112 or endian != 0x12345678:
        raise ApkError("Invalid DEX header sizes/endian: " + filename)
    data_size, data_off = struct.unpack_from("<II", data, 104)
    if data_off > file_size or data_size > file_size - data_off:
        raise ApkError("Invalid DEX data section")
    result = {"file": filename, "version": version, "bytes": file_size,
              "sha256": hashlib.sha256(data).hexdigest(), "dataBytes": data_size}
    for i, key in enumerate(FIELDS):
        size, offset = struct.unpack_from("<II", data, 56 + i * 8)
        if (size and (offset < header_size or offset + size * STRIDES[i] > file_size)) or (not size and offset):
            raise ApkError("Invalid DEX table: " + key)
        result[key] = size
    return result

def inspect_dex(apk):
    summary = validate(apk)
    with zipfile.ZipFile(apk) as z:
        rows = [parse_header(z.read(name), name) for name in summary["dexFiles"]]
    for i, row in enumerate(rows, 1):
        expected = "classes.dex" if i == 1 else "classes%d.dex" % i
        if row["file"] != expected:
            raise ApkError("Missing or out-of-order multidex entry: " + expected)
    return rows
