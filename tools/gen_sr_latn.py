#!/usr/bin/env python3
"""Generates res/values-b+sr+Latn/strings.xml from the Serbian Cyrillic strings (exact alphabet mapping).
Run after changing values-sr/strings.xml: python3 tools/gen_sr_latn.py"""
import pathlib, re
root = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/res"
M = dict(zip("АБВГДЂЕЖЗИЈКЛМНОПРСТЋУФХЦЧШ", "A B V G D Đ E Ž Z I J K L M N O P R S T Ć U F H C Č Š".split()))
M.update({"Љ": "Lj", "Њ": "Nj", "Џ": "Dž"})
def latin(text):
    out = []
    for i, ch in enumerate(text):
        up = ch.upper()
        if up not in M:
            out.append(ch); continue
        lat = M[up]
        if ch.islower(): out.append(lat.lower())
        elif len(lat) == 2 and i + 1 < len(text) and text[i + 1].isupper(): out.append(lat.upper())
        else: out.append(lat)
    return "".join(out)
src = (root / "values-sr/strings.xml").read_text()
dst = root / "values-b+sr+Latn"
dst.mkdir(exist_ok=True)
# Only text between tags is converted (names/attributes stay).
(dst / "strings.xml").write_text(re.sub(r">([^<]*)<", lambda m: ">" + latin(m.group(1)) + "<", src))
print("written", dst / "strings.xml")
