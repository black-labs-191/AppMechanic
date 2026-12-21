"""Strict host-side JSONL parser for the Android Studio CLI protocol.

No process is launched here; transport owners handle cancellation and credentials.
"""
import json
from .archive import ProjectFormatError

EVENTS = frozenset({"progress","result","error"})
MAX_EVENT = 256 * 1024

def parse_event(line):
    if not isinstance(line, str) or len(line.encode("utf-8")) > MAX_EVENT:
        raise ProjectFormatError("Invalid or oversized Studio event")
    try:
        data=json.loads(line)
    except (ValueError, UnicodeError) as exc:
        raise ProjectFormatError("Invalid Studio JSONL") from exc
    if not isinstance(data,dict) or data.get("event") not in EVENTS:
        raise ProjectFormatError("Unknown Studio event")
    return data

class StudioEventReader:
    def __init__(self):
        self.finished=False
        self.events=0

    def accept(self,line):
        if self.finished:
            raise ProjectFormatError("Event after terminal Studio result")
        event=parse_event(line)
        self.events+=1
        if event["event"] in ("result","error"):
            self.finished=True
        return event

    def complete(self):
        if not self.finished:
            raise ProjectFormatError("Studio stream ended without result or error")
        return True
