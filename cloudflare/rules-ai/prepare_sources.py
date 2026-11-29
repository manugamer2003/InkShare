import hashlib
import json
import re
import urllib.request
import unicodedata
import logging
from pathlib import Path
from pypdf import PdfReader

ROOT = Path(__file__).parent
logging.getLogger('pypdf').setLevel(logging.ERROR)
SOURCES = [
    ("comprehensive", "Reglas completas", "2.3.0 · Vigente 2026-10-16", "GENERAL", "https://files.disneylorcana.com/CRUpdate_EN_Oct-2026.pdf"),
    ("packrush", "Pack Rush", "Consultado 2026-11-08", "PACK_RUSH", "https://files.disneylorcana.com/OPPack_Rush_QuickRules_EN.pdf"),
    ("coconut", "Coconut Beta", "Consultado 2026-11-08", "COCONUT", "https://files.disneylorcana.com/FormatCoconut_Rules.pdf"),
    ("hyperia", "Notas de Hyperia City", "Consultado 2026-11-08", "GENERAL", "https://files.disneylorcana.com/Hyperia-set-notes_EN.pdf"),
]
chunks = []
for key, title, version, mode, url in SOURCES:
    target = ROOT / (key + ".pdf")
    if not target.exists():
        with urllib.request.urlopen(url, timeout=60) as response:
            target.write_bytes(response.read())
    reader = PdfReader(target)
    texts = []
    for page_number, page in enumerate(reader.pages, 1):
        text = page.extract_text() or ""
        text = re.sub(r"[ \t]+", " ", text).strip()
        if len(text) < 50:
            raise ValueError(f"Página sin texto: {key} {page_number}")
        texts.append(text)
        start = 0
        part = 0
        while start < len(text):
            end = min(start + 3500, len(text))
            if end < len(text):
                boundary = text.rfind("\n", start + 2200, end)
                if boundary > start:
                    end = boundary
            fragment=text[start:end]
            normalized=''.join(c for c in unicodedata.normalize('NFKD',fragment.lower()) if not unicodedata.combining(c))
            terms=' '+' '.join(sorted(set(w for w in re.split('[^a-z0-9]+',normalized) if len(w)>2)))+' '
            chunks.append(dict(id=f"{key}-{page_number}-{part}", title=title, version=version,
                               format=mode, url=url + f"#page={page_number}", text=fragment, terms=terms))
            if end == len(text):
                break
            start = max(start + 1, end - 350)
            part += 1
    (ROOT / (key + ".txt")).write_text("\n\n".join(texts), encoding="utf-8")
    print(key, len(reader.pages), "páginas")
payload = json.dumps(dict(schema=1, chunks=chunks), ensure_ascii=False, separators=(",", ":"))
assert len(payload.encode()) <= 850000
bundle = dict(version=hashlib.sha256(payload.encode()).hexdigest(), payload=payload)
(ROOT / "reglas-oficiales.json").write_text(json.dumps(bundle, ensure_ascii=False), encoding="utf-8")
print(len(chunks), "fragmentos,", len(payload.encode()), "bytes")
