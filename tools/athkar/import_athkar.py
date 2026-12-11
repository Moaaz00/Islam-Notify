#!/usr/bin/env python3
"""Builds app/src/main/assets/athkar/athkar.json from the athkar notes in the Obsidian vault.

    python3 tools/athkar/import_athkar.py ~/Documents/Obsidian/MainVault [--check]

Reads (never writes) Notes/الأذكار.md and every note it links. Also reads, next to this script:
  extra.json  what the notes can't say: list/occasion keys and English names, splits, reward
              levels, per-list counts, translations that still need the user's review;
  ids.json    note (or note#label) -> stable dhikr id and short title. New notes get a new id here,
              so the user's edited lists keep pointing at the same dhikr after every import.
Writes athkar.json and build/athkar/import-report.html (every guess and flag, per list).
--check only reports whether athkar.json would change (exit code 1 if it would).

Wording is never changed: only invisible characters are removed (U+200C and friends, a stray
space before a haraka, double spaces).
"""
import html
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
OUT_JSON = os.path.join(REPO, "app", "src", "main", "assets", "athkar", "athkar.json")
OUT_REPORT = os.path.join(REPO, "build", "athkar", "import-report.html")
MOC_NAME = "الأذكار"

FIELD_NAMES = ("اللفظ", "اللفظ و العدد", "الترجمة", "العدد", "المرات", "عدد المرات", "الفضل",
               "الفضل بالإنجليزية", "الوقت", "المصدر", "المصادر", "الأحاديث")
TEXT_FIELDS = ("اللفظ", "اللفظ و العدد")
COUNT_FIELDS = ("العدد", "المرات", "عدد المرات")
SOURCE_FIELDS = ("المصدر", "المصادر", "الأحاديث")
FIELD_LINE = re.compile(r"^\s*(?:\*\*)?\s*([^\*:\n]{2,25}?)\s*:\s*(?:\*\*)?\s*(.*)$")
HARAKAT = re.compile(r"[ؐ-ًؚ-ٰٟۖ-ۭـ]")
INVISIBLE = re.compile(r"[​-‏‪-‮⁦-⁩﻿]")
BULLET = re.compile(r"^\s{0,3}[\*\-]\s+")
COUNT_IN_BULLET = re.compile(r"\s*\(([^()]*(?:مرة|مرات|مرتين)[^()]*)\)\s*$")


# ---------------------------------------------------------------- text helpers

def clean(text):
    """Removes invisible characters and link markup only; the wording stays exactly as written."""
    if text is None:
        return None
    text = INVISIBLE.sub("", text).replace("\u00A0", " ")
    # Obsidian and markdown links keep only what the reader sees: [[a|b]] -> b, [x](url) -> x.
    text = re.sub(r"\[\[([^\]|]+)\]\]\([^)]*\)", r"\1", text)
    text = re.sub(r"\[([^\]]+)\]\(https?://[^)]*\)", r"\1", text)
    text = re.sub(r"\[\[(?:[^\]|]+\|)?([^\]]+)\]\]", r"\1", text)
    text = re.sub(r"[ \t]+(?=[ً-ْٰ])", "", text)  # "أَنْت َ" -> "أَنْتَ"
    text = re.sub(r"[ \t]{2,}", " ", text)
    return "\n".join(line.strip() for line in text.split("\n")).strip()


def key_of(text):
    """Loose form for matching labels and texts: no harakat, one spelling of alef/yaa/taa."""
    text = HARAKAT.sub("", clean(text) or "")
    for a, b in (("أ", "ا"), ("إ", "ا"), ("آ", "ا"), ("ٱ", "ا"), ("ى", "ي"), ("ة", "ه")):
        text = text.replace(a, b)
    return re.sub(r"[\s,،.:؛]+", "", text)


def short_title(name):
    return re.sub(r"\s*\.{2,}\s*$", "", name).strip()


# ---------------------------------------------------------------- report

class Report:
    def __init__(self):
        self.flags = []  # (where, message)

    def flag(self, where, message):
        self.flags.append((where, message))


# ---------------------------------------------------------------- notes

def read_note(vault, name):
    path = os.path.join(vault, "Notes", name + ".md")
    text = open(path, encoding="utf-8").read()
    body = re.sub(r"^---\n.*?\n---\n", "", text, flags=re.S)
    fields, current = {}, None
    for raw in body.split("\n"):
        line = raw.replace("**", "").rstrip()
        m = FIELD_LINE.match(line)
        if m and m.group(1).strip() in FIELD_NAMES and not raw.startswith("\t"):
            current = m.group(1).strip()
            fields[current] = [m.group(2)]
        elif current:
            fields[current].append(raw.rstrip() if current in SOURCE_FIELDS else line)
    return {k: "\n".join(v).strip() for k, v in fields.items()}


def first_field(fields, names):
    for name in names:
        if fields.get(name):
            return fields[name]
    return ""


def is_label(label):
    return 2 <= len(label) <= 30 and not HARAKAT.search(label)


def parse_parts(text):
    """One paragraph, «label: text» lines, or «* » bullets -> [{label, index, text, count}]."""
    lines = [l for l in (text or "").split("\n") if l.strip()]
    if not lines:
        return []
    if all(BULLET.match(l) for l in lines):
        parts = []
        for i, l in enumerate(lines):
            body = BULLET.sub("", l).strip()
            m = COUNT_IN_BULLET.search(body)
            count = m.group(1) if m else None
            if m:
                body = body[:m.start()].strip()
            parts.append({"label": None, "index": i, "text": clean(body), "count": count})
        return parts
    labelled = []
    for l in lines:
        m = re.match(r"^([^:]{2,40}?)\s*:\s*(.+)$", l.strip())
        if m and is_label(m.group(1).strip()):
            labelled.append((m.group(1).strip(), m.group(2).strip()))
        else:
            labelled.append((None, l.strip()))
    if any(label for label, _ in labelled) and all(label for label, _ in labelled):
        return [{"label": label, "index": i, "text": clean(body), "count": None}
                for i, (label, body) in enumerate(labelled)]
    return [{"label": None, "index": 0, "text": clean(" ".join(lines)), "count": None}]


def parse_count(raw):
    """-> (count, understood). «غير مقيد», a missing count and «مرة واحدة» (and its typos) are 1."""
    text = clean(raw or "")
    if not text or "غير مقيد" in text:
        return 1, True
    if re.search(r"مر[ةو] واحد[ةه]", text):
        return 1, True
    if "مرتين" in text:
        return 2, True
    m = re.search(r"(\d+)\s*(?:مرة|مرات|\))", text) or re.search(r"\((\d+)\)", text)
    if m:
        return int(m.group(1)), True
    return 1, False


def per_list_lines(text, list_labels):
    """«label: value» lines whose label names a list -> {list_key: value}."""
    out = {}
    for line in (text or "").split("\n"):
        m = re.match(r"^\s*[\*\-]?\s*([^:]{2,30}?)\s*:\s*(.*)$", line)
        if m and m.group(1).strip() in list_labels:
            for key in list_labels[m.group(1).strip()]:
                out[key] = m.group(2).strip()
    return out


ENGLISH = re.compile(r"^English(?:\s*\(الترجمة\))?\s*:\s*(.*)$")


def parse_english(line):
    """«English: Book N (notes) — url» -> dict; «English: not found» -> {"notFound": True}."""
    m = ENGLISH.match(line.strip())
    rest = m.group(1).strip()
    if rest.lower().startswith("not found"):
        return {"notFound": True}
    m2 = re.match(r"^(.*?)\s+—\s+(https?://\S+)(.*)$", rest)
    if not m2:
        return {"bad": rest}
    name, link, tail = m2.group(1), m2.group(2), m2.group(3)
    notes = " ".join(re.findall(r"\(([^()]*)\)", name + " " + tail)).lower()
    plain = re.sub(r"\s*\([^()]*\)", "", name).strip()
    return {
        "name": plain,
        "link": link,
        "similar": "similar wording" in notes,
        "otherSource": "other source" in notes,
        "machine": "machine translation" in notes,
    }


INLINE_SOURCE = re.compile(r"(?:روى|رواه|أخرجه)\s+(?:[^\s(]+\s+و)?(البخاري|مسلم|أبو داود|الترمذي|النسائي|ابن ماجه|أحمد)\s*\(\s*(\d+)\s*\)")


def parse_hadiths(text, where, report):
    """The source section -> (hadiths, translationFrom)."""
    entries, current = [], None
    translation_from = []
    for raw in (text or "").split("\n"):
        if not raw.strip():
            continue
        stripped = raw.strip().replace("**", "")
        if ENGLISH.match(stripped):
            info = parse_english(stripped)
            if "bad" in info:
                report.flag(where, f"English line not understood: {info['bad']}")
                continue
            if stripped.startswith("English (الترجمة)"):
                if not info.get("notFound"):
                    translation_from.append({"name": info["name"], "link": info["link"]})
                continue
            if current is None:
                current = {"text": [], "meta": [], "en": None}
                entries.append(current)
            if current["en"] is None:
                current["en"] = info
            else:  # an English line without its own hadith text: a new entry
                current = {"text": [], "meta": [], "en": info}
                entries.append(current)
            continue
        if BULLET.match(raw) and not raw.startswith("\t"):
            current = {"text": [BULLET.sub("", raw).strip()], "meta": [], "en": None}
            entries.append(current)
            continue
        if current is None:
            current = {"text": [], "meta": [], "en": None}
            entries.append(current)
        is_meta = raw.startswith("\t") or re.search(r"(الراوي\s*:|المحدث\s*:|خلاصة حكم المحدث|الصفحة أو الرقم|التخريج\s*:)", stripped)
        (current["meta"] if is_meta else current["text"]).append(stripped)

    hadiths = []
    for e in entries:
        meta = " | ".join(e["meta"])
        body = clean("\n".join(e["text"])) or None

        def grab(pattern):
            m = re.search(pattern, meta)
            return clean(m.group(1)).strip(" |") if m else None

        grade = grab(r"خلاصة حكم المحدث\s*:\s*(.+?)\s*(?=\||الراوي\s*:|$)")
        narrator = grab(r"الراوي\s*:\s*(.+?)\s*(?=\||$)")
        book = grab(r"(?<!\w)المصدر\s*:\s*(.+?)\s*(?=\||الصفحة|$)")
        number = grab(r"الصفحة أو الرقم\s*:\s*([^|]+?)\s*(?=\||خلاصة|$)")
        source = " ".join(x for x in (book, number) if x) or None
        if source is None and body:
            m = INLINE_SOURCE.search(body)
            if m:
                source = f"{m.group(1)} {m.group(2)}"
        h = {"text": body, "narrator": narrator, "source": source, "grade": grade}
        en = e["en"]
        if en and not en.get("notFound"):
            h.update({"sourceEn": en["name"], "link": en["link"]})
            for flag in ("similar", "otherSource", "machine"):
                if en[flag]:
                    h[flag] = True
        h = {k: v for k, v in h.items() if v not in (None, "", False)}
        if h:
            hadiths.append(h)
    return hadiths, translation_from


def parse_virtue(raw, list_key, list_labels, item_text=None):
    """-> (virtue, default kind). «ذكر طيب» / «دعاء طيب» become the app's own default text.

    A virtue in «* wording: virtue» bullets gives each wording its own virtue."""
    text = clean(raw or "")
    if not text:
        return None, None
    per_list = per_list_lines(text, list_labels)
    if per_list:
        text = per_list.get(list_key, "")
        if not text:
            return None, None
    lines = [l for l in text.split("\n") if l.strip()]
    if len(lines) > 1 and all(BULLET.match(l) for l in lines):
        bodies = [BULLET.sub("", l).strip() for l in lines]
        if item_text:
            for body in bodies:
                m = re.match(r"^(.{2,80}?)\s*:\s*(.+)$", body)
                if m and key_of(m.group(1)) == key_of(item_text):
                    return m.group(2).strip(), None
        text = "\n".join(bodies)
    text = text.strip()
    if text in ("ذكر طيب", "ذكر طيب."):
        return None, None
    if text in ("دعاء طيب", "دعاء طيب."):
        return None, "dua"
    m = re.match(r"^(?:ذكر|دعاء) طيب\s*[,،.]\s*(.+)$", text)
    if m:  # «ذكر طيب, من الأدعية الجامعة»: the second half says more
        text = m.group(1).strip()
    return text, None


# ---------------------------------------------------------------- MOC

def read_moc(vault):
    text = open(os.path.join(vault, "Notes", MOC_NAME + ".md"), encoding="utf-8").read()
    text = text.split("## المصادر")[0]
    heading, sub, out = None, None, []
    for line in text.split("\n"):
        m = re.match(r"^##\s*(.+?)\s*:?\s*$", line)
        if m:
            heading, sub = m.group(1).rstrip(":").strip(), None
            continue
        m = re.match(r"^\s*\*\*(.+?)\*\*", line)
        if m:
            sub = m.group(1).strip().rstrip(":").strip()
            continue
        for link, alias in re.findall(r"\[\[([^\]|]+)(?:\|([^\]]+))?\]\]", line):
            out.append((heading, sub, link.strip(), (alias or "").strip() or None))
    return out


# ---------------------------------------------------------------- build

class Builder:
    def __init__(self, vault, extra, ids, report):
        self.vault, self.extra, self.ids, self.report = vault, extra, ids, report
        self.athkar = {}       # id -> dhikr json
        self.notes = {}        # name -> fields
        self.held = []         # notes whose translation was held back
        self.new_ids = []

    def note(self, name):
        if name not in self.notes:
            self.notes[name] = read_note(self.vault, name)
        return self.notes[name]

    def dhikr_id(self, key, list_key, title):
        entry = self.ids.get(key)
        if entry:
            return entry["id"], entry.get("title") or title
        base = re.sub(r"[^a-z0-9]+", "_", list_key.lower()).strip("_")
        n = 1
        taken = {v["id"] for v in self.ids.values()}
        while f"{base}_{n}" in taken:
            n += 1
        new_id = f"{base}_{n}"
        self.ids[key] = {"id": new_id, "title": title}
        self.new_ids.append((key, new_id))
        return new_id, title

    def add_dhikr(self, dhikr_id, title, text, translation, hadiths, translation_from, where):
        """Registers a dhikr once; returns the per-item text/translation overrides needed."""
        existing = self.athkar.get(dhikr_id)
        if existing is None:
            d = {"id": dhikr_id, "title": title, "text": text}
            if translation:
                d["translation"] = translation
            if translation_from and translation:
                d["translationFrom"] = translation_from
            d["hadiths"] = hadiths
            self.athkar[dhikr_id] = d
            return None, None
        if existing["text"] == text:
            same_tr = existing.get("translation") == translation
            return None, (None if same_tr else (translation or None))
        return text, translation

    BOOKS_AR = {"Sahih al-Bukhari": "صحيح البخاري", "Sahih Muslim": "صحيح مسلم", "Sunan Abi Dawud": "سنن أبي داود",
                "Jami` at-Tirmidhi": "سنن الترمذي", "Sunan an-Nasa'i": "سنن النسائي", "Sunan Ibn Majah": "سنن ابن ماجه",
                "Musnad Ahmad": "مسند أحمد"}

    def arabic_source(self, hadith, where):
        """A hadith quoted inline without its number: its English book and number, in Arabic."""
        m = re.match(r"^(.*?)\s+(\d+)[a-z]?$", hadith.get("sourceEn") or "")
        if m and m.group(1) in self.BOOKS_AR:
            self.report.flag(where, f"Arabic source taken from the English one: {hadith['sourceEn']}")
            return f"{self.BOOKS_AR[m.group(1)]} {m.group(2)}"
        return None

    def pick_hadith(self, hadiths, text, reference, where, quote):
        """The hadith the chip cites: extra.json's choice, else the first that quotes this wording
        (bullet notes cite one hadith per wording), else the first with a source."""
        if reference is not None:
            if reference == "":
                return None
            found = next((h for h in hadiths if h.get("source") == reference), None)
            if not found:
                self.report.flag(where, f"reference «{reference}» from extra.json is not among the note's sources")
            return found
        # A wording may hold its quote in brackets: «الإكثار من الدعاء (أقرب ما يكون العبد…)».
        for loose in [key_of(t)[:30] for t in [text] + re.findall(r"\(([^()]+)\)", text or "")] if quote else []:
            quoting = [h for h in hadiths if loose and h.get("text") and loose in key_of(h["text"])]
            found = next((h for h in quoting if h.get("source")), None) or next(iter(quoting), None)
            if found:
                return found
        return next((h for h in hadiths if h.get("source")), None) or next(iter(hadiths), None)

    def item_for(self, list_key, note_name, part, count, virtue, virtue_default, occasion, section,
                 hadiths, translation_from, translation, title_hint, where, id_key, reference=None, quote=False):
        dhikr_id, title = self.dhikr_id(id_key, list_key, title_hint)
        text_override, tr_override = self.add_dhikr(dhikr_id, title, part, translation, hadiths, translation_from, where)
        item = {"dhikr": dhikr_id}
        if text_override:
            item["text"] = text_override
            if tr_override:
                item["translation"] = tr_override
        elif tr_override:
            item["translation"] = tr_override
        item["count"] = count
        if section:
            item["section"] = section
        if virtue:
            item["virtue"] = virtue
        if virtue_default:
            item["virtueDefault"] = virtue_default
        ref = self.pick_hadith(hadiths, part, reference, where, quote)
        source = ref and (ref.get("source") or self.arabic_source(ref, where))
        if source:
            item["reference"] = source
        if ref and ref.get("sourceEn"):
            item["referenceEn"] = ref["sourceEn"]
        if occasion:
            item["occasion"] = occasion
        return item

    def build_items(self, list_key, occasion_name, heading, sub, note_name, alias, section):
        where = f"{list_key} · {note_name}"
        rep = self.report
        f = self.note(note_name)
        over = self.extra["notes"].get(note_name, {})
        labels = self.extra["listLabels"]
        held = note_name in self.extra["needsReview"]
        if held and note_name not in self.held:
            self.held.append(note_name)

        hadiths, translation_from = parse_hadiths(first_field(f, SOURCE_FIELDS), where, rep)
        if not first_field(f, SOURCE_FIELDS):
            rep.flag(where, "no source section: no chip and no hadith sheet")
        if "الفضل بالإنجليزية" in f:
            rep.flag(where, "has «الفضل بالإنجليزية» (read as the English virtue)")
        self.virtue_en = clean(f.get("الفضل بالإنجليزية")) or None

        text_raw = first_field(f, TEXT_FIELDS)
        tr_raw = "" if held else f.get("الترجمة", "")
        parts = parse_parts(text_raw)
        tr_parts = parse_parts(tr_raw) if tr_raw else []
        count_raw = first_field(f, COUNT_FIELDS)
        count_by_list = per_list_lines(count_raw, labels)
        virtue_raw = f.get("الفضل", "")

        def count_for(part_hint=None):
            if list_key in over.get("count", {}):
                return over["count"][list_key]
            raw = part_hint or count_by_list.get(list_key, count_raw)
            n, ok = parse_count(raw)
            if not ok:
                rep.flag(where, f"count not understood («{clean(raw)[:60]}»): using 1")
            return n

        def virtue_for(item_id=None, text=None):
            ov = over.get("virtue", {})
            for k in (f"{list_key}:{item_id}", list_key):
                if k in ov:
                    return (ov[k] or None), None
            v, kind = parse_virtue(virtue_raw, list_key, labels, text)
            if v and "\n" in v:
                rep.flag(where, "virtue has several parts: shown whole (add an override in extra.json to pick one)")
            return v, kind

        def reference_for(item_id=None):
            ov = over.get("reference", {})
            for k in (f"{list_key}:{item_id}", list_key):
                if k in ov:
                    return ov[k]
            return None

        # ---- a MOC link whose alias names a wording the note only mentions (extra.json → aliases)
        alias_spec = over.get("aliases", {}).get(alias) if alias else None
        if alias_spec:
            s = alias_spec
            key = next((k for k, e in self.ids.items() if e["id"] == s["id"]), None) or f"{note_name}|{alias}"
            self.ids.setdefault(key, {"id": s["id"], "title": s["title"]})
            v, kind = virtue_for(s["id"], s["text"])
            item = self.item_for(list_key, note_name, clean(s["text"]), s.get("count", 1), v, kind, None, section,
                                 hadiths, translation_from, s.get("translation"), s["title"], where, key,
                                 s.get("reference"))
            if not s.get("translation"):
                rep.flag(where, f"«{alias}» has no translation in the note")
            return [item]

        items = []
        # ---- explicit split from extra.json
        split = over.get("split", {})
        spec = split.get(list_key) or split.get("*")
        if spec:
            # Verse numbers in the notes and the reader's verse separators mark the same words.
            def split_wording(text):
                return key_of(re.sub(r"[﴿﴾۝]|\(\d+\)", "", text.replace("\u2060", "")))

            loose = split_wording(text_raw)
            for s in spec:
                if split_wording(s["text"]) not in loose:
                    rep.flag(where, f"split text «{s['text'][:30]}» is no longer in the note: update extra.json")
                if s.get("translation") and not held and s["translation"].lower() not in (tr_raw or "").lower():
                    rep.flag(where, f"split translation «{s['translation'][:30]}» is no longer in the note")
                v, kind = virtue_for(s["id"], s["text"])
                key = next((k for k, e in self.ids.items() if e["id"] == s["id"]), None) or f"{note_name}#{s['id']}"
                self.ids.setdefault(key, {"id": s["id"], "title": s.get("title") or short_title(note_name)})
                count = s["count"] if "count" in s else count_for()
                item = self.item_for(list_key, note_name, clean(s["text"]), count, v, kind, None, section,
                                     hadiths, s.get("translationFrom", translation_from), None if held else s.get("translation"),
                                     s.get("title") or short_title(note_name), where, key, reference_for(s["id"]))
                items.append(item)
            return self.finish(items, over, list_key)

        if not parts:
            # Notes with no اللفظ (e.g. «الدعاء بين الأذان والإقامة لا يرد»): the hadith is the text.
            first = next((h["text"] for h in hadiths if h.get("text")), None)
            if not first:
                rep.flag(where, "no اللفظ and no hadith text: skipped")
                return []
            rep.flag(where, "no اللفظ: the first hadith's Arabic is used as the page text")
            parts = [{"label": None, "index": 0, "text": first, "count": None}]

        def translation_for(part):
            if not tr_parts:
                return None
            if part["label"] is not None:
                for t in tr_parts:
                    if t["label"] is not None and key_of(t["label"]) == key_of(part["label"]):
                        return t["text"]
                if len(parts) == 1 and len(tr_parts) == 1:
                    return tr_parts[0]["text"]
                rep.flag(where, f"no translation part labelled «{part['label']}»")
                return None
            if len(parts) == 1:
                if len(tr_parts) == 1:
                    return tr_parts[0]["text"]
                rep.flag(where, "one Arabic text but several translation parts: joined")
                return "\n\n".join(t["text"] for t in tr_parts)
            if part["index"] < len(tr_parts):
                return tr_parts[part["index"]]["text"]
            rep.flag(where, f"no translation for bullet {part['index'] + 1}")
            return None

        bullets = parts[0]["label"] is None and len(parts) > 1
        list_labelled = all(p["label"] in labels for p in parts if p["label"]) and parts[0]["label"] is not None

        if list_labelled:
            chosen = next((p for p in parts if list_key in labels[p["label"]]), None)
            if chosen is None:
                rep.flag(where, f"no wording labelled for this list: using «{parts[0]['label']}»")
                chosen = parts[0]
            id_key = f"{note_name}#{chosen['label']}" if f"{note_name}#{chosen['label']}" in self.ids else note_name
            base = parts[0] if id_key == note_name else chosen
            # The dhikr's own text is the first wording; other lists carry their own.
            dhikr_id, title = self.dhikr_id(id_key, list_key, short_title(note_name))
            if dhikr_id not in self.athkar:
                self.add_dhikr(dhikr_id, title, base["text"], translation_for(base), hadiths, translation_from, where)
            v, kind = virtue_for(dhikr_id, chosen["text"])
            item = self.item_for(list_key, note_name, chosen["text"], count_for(), v, kind, None, section,
                                 hadiths, translation_from, translation_for(chosen), title, where, id_key,
                                 reference_for(dhikr_id))
            items.append(item)
        elif bullets:
            for p in parts:
                v, kind = virtue_for(None, p["text"])
                title = re.sub(HARAKAT, "", p["text"])[:40]
                items.append(self.item_for(list_key, note_name, p["text"], count_for(p["count"]), v, kind, None,
                                           section, hadiths, translation_from, translation_for(p), title, where,
                                           f"{note_name}#{p['index'] + 1}", quote=True))
        else:
            selected = parts
            moment = True
            if len(parts) > 1 or parts[0]["label"]:
                by_sub = [p for p in parts if p["label"] and sub and key_of(p["label"]) == key_of(sub)]
                by_alias = [p for p in parts if alias and key_of(p["text"]).startswith(key_of(alias)[:20])]
                if by_sub or by_alias:
                    selected, moment = (by_sub or by_alias)[:1], False
            for p in selected:
                occasion = None
                if p["label"] and moment:
                    occasion = {"ar": p["label"]}
                    en = self.extra["moments"].get(p["label"])
                    if en:
                        occasion["en"] = en
                    else:
                        rep.flag(where, f"moment «{p['label']}» has no English name in extra.json")
                tr = translation_for(p)
                if tr and occasion and occasion.get("en") and tr.lower().startswith(occasion["en"].lower()):
                    tr = tr.split(":", 1)[1].strip() if ":" in tr else tr
                id_key = note_name if len(parts) == 1 else f"{note_name}#{p['label'] or p['index'] + 1}"
                if len(parts) == 1:
                    title = short_title(note_name)
                elif not moment:  # the MOC picked this wording: its alias (or the note) names it
                    title = short_title(alias or note_name)
                else:
                    title = f"{short_title(note_name)} ({p['label']})"
                v, kind = virtue_for(None, p["text"])
                ref = reference_for()
                items.append(self.item_for(list_key, note_name, p["text"], count_for(), v, kind, occasion, section,
                                           hadiths, translation_from, tr, title, where, id_key, ref))
        return self.finish(items, over, list_key)

    def finish(self, items, over, list_key):
        for item in items:
            if self.virtue_en and item.get("virtue"):
                item["virtueEn"] = self.virtue_en
            levels = over.get("levels", {}).get(list_key)
            if levels:
                item["levels"] = levels
                item.pop("virtue", None)
                item.pop("virtueDefault", None)
                item.pop("reference", None)
                item.pop("referenceEn", None)
                item["count"] = max(item["count"], max(l["count"] for l in levels))
            prayers = over.get("prayers", {}).get(list_key)
            if prayers:
                item["prayers"] = prayers
        return items

    def build(self):
        moc = read_moc(self.vault)
        ex = self.extra
        daily, occasions = {}, []
        occasion_index = {}
        for heading, sub, note_name, alias in moc:
            if heading in ex["daily"]:
                meta = ex["daily"][heading]
                lst = daily.setdefault(meta["key"], {"key": meta["key"], "kind": "daily", "nameAr": meta["nameAr"],
                                                     "nameEn": meta["nameEn"], "sections": [], "items": []})
                section = None
                if sub:
                    s = ex["sections"].get(sub)
                    if not s:
                        self.report.flag(heading, f"section «{sub}» has no key in extra.json: left without a section")
                    else:
                        section = s["key"]
                        if s["key"] not in [x["key"] for x in lst["sections"]]:
                            lst["sections"].append({"key": s["key"], "nameAr": s["nameAr"], "nameEn": s["nameEn"]})
                lst["items"] += self.build_items(meta["key"], None, heading, sub, note_name, alias, section)
                continue
            group = ex["groups"].get(heading)
            if not group:
                self.report.flag(heading, "category has no key in extra.json: skipped")
                continue
            occ_name = sub or heading
            occ = ex["occasions"].get(occ_name)
            if not occ:
                self.report.flag(heading, f"occasion «{occ_name}» has no key in extra.json: skipped")
                continue
            key = f"{group['key']}.{occ['key']}"
            if key not in occasion_index:
                lst = {"key": key, "kind": "occasion",
                       "group": {"key": group["key"], "nameAr": group["nameAr"], "nameEn": group["nameEn"]},
                       "nameAr": occ.get("nameAr") or (group["nameAr"] if not sub else sub),
                       "nameEn": occ["nameEn"], "items": []}
                occasion_index[key] = lst
                occasions.append(lst)
                if re.search(r"إلي(?=\s)", lst["nameAr"]):
                    self.report.flag(key, f"title «{lst['nameAr']}» is shown as written (إلي, not إلى)")
            occasion_index[key]["items"] += self.build_items(key, occ_name, heading, sub, note_name, alias, None)
        lists = [daily[k] for k in ex["dailyOrder"] if k in daily]
        for lst in lists:
            if not lst["sections"]:
                del lst["sections"]
        return {"version": 2, "athkar": list(self.athkar.values()), "lists": lists + occasions}


# ---------------------------------------------------------------- report html

def write_report(path, content, report, builder):
    esc = html.escape
    out = ["<!DOCTYPE html><html><head><meta charset='utf-8'><title>Athkar import report</title>",
           "<style>body{font:14px/1.6 sans-serif;margin:24px;background:#f6f4ec}table{border-collapse:collapse;margin:8px 0}"
           "td,th{border:1px solid #ccc;padding:4px 8px;vertical-align:top;text-align:start}.ar{direction:rtl}"
           ".no{color:#a33}.muted{color:#777}</style></head><body>",
           f"<h1>Athkar import report</h1><p>{len(content['athkar'])} athkar, {len(content['lists'])} lists.</p>"]
    out.append(f"<h2>Flags ({len(report.flags)})</h2><table><tr><th>Where</th><th>What</th></tr>")
    for where, msg in report.flags:
        out.append(f"<tr><td class='ar'>{esc(where)}</td><td class='ar'>{esc(msg)}</td></tr>")
    out.append("</table>")
    out.append("<h2>Translations held back until you approve them (extra.json → needsReview)</h2><ul>")
    for name in builder.held:
        out.append(f"<li class='ar'>{esc(name)}: {esc(builder.extra['needsReview'][name])}</li>")
    out.append("</ul>")
    if builder.new_ids:
        out.append("<h2>New ids (written to ids.json)</h2><ul>")
        for key, new_id in builder.new_ids:
            out.append(f"<li><code>{esc(new_id)}</code> <span class='ar'>{esc(key)}</span></li>")
        out.append("</ul>")
    athkar = {a["id"]: a for a in content["athkar"]}
    for lst in content["lists"]:
        out.append(f"<h2 class='ar'>{esc(lst['nameAr'])} <span class='muted'>({esc(lst['key'])} · {esc(lst['nameEn'])})</span></h2>")
        out.append("<table><tr><th>#</th><th>Text</th><th>Count</th><th>Virtue</th><th>Translation</th><th>Source</th></tr>")
        for i, it in enumerate(lst["items"], 1):
            d = athkar[it["dhikr"]]
            text = it.get("text") or d["text"]
            tr = it.get("translation") or (d.get("translation") if not it.get("text") else None)
            virtue = it.get("virtue") or ("levels: " + ", ".join(str(l["count"]) for l in it["levels"]) if it.get("levels")
                                          else f"(default: {'دعاء طيب' if it.get('virtueDefault') == 'dua' else 'ذكر طيب'})")
            occ = f"<div class='muted'>{esc(it['occasion']['ar'])}</div>" if it.get("occasion") else ""
            out.append(f"<tr><td>{i}</td><td class='ar'>{occ}{esc(text)}</td><td>{it['count']}</td><td class='ar'>{esc(virtue)}</td>"
                       f"<td>{esc(tr) if tr else '<span class=no>none</span>'}</td>"
                       f"<td>{esc(it.get('reference') or '')}<br><span class='muted'>{esc(it.get('referenceEn') or '')}</span></td></tr>")
        out.append("</table>")
    out.append("</body></html>")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path, "w", encoding="utf-8").write("\n".join(out))


def main(argv):
    args = [a for a in argv[1:] if not a.startswith("--")]
    if not args:
        print(__doc__)
        return 2
    vault = os.path.expanduser(args[0])
    extra = json.load(open(os.path.join(HERE, "extra.json"), encoding="utf-8"))
    ids_path = os.path.join(HERE, "ids.json")
    ids = json.load(open(ids_path, encoding="utf-8"))
    report = Report()
    builder = Builder(vault, extra, ids, report)
    content = builder.build()
    text = json.dumps(content, ensure_ascii=False, indent=2) + "\n"
    old = open(OUT_JSON, encoding="utf-8").read() if os.path.exists(OUT_JSON) else ""
    if "--check" in argv:
        print("athkar.json is up to date" if old == text else "athkar.json would change")
        return 0 if old == text else 1
    open(OUT_JSON, "w", encoding="utf-8").write(text)
    open(ids_path, "w", encoding="utf-8").write(json.dumps(ids, ensure_ascii=False, indent=1) + "\n")
    write_report(OUT_REPORT, content, report, builder)
    print(f"{len(content['athkar'])} athkar, {len(content['lists'])} lists, {len(report.flags)} flags, "
          f"{len(builder.held)} translations held back, {len(builder.new_ids)} new ids")
    print(f"wrote {os.path.relpath(OUT_JSON, REPO)} and {os.path.relpath(OUT_REPORT, REPO)}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
