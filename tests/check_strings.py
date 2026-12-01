#!/usr/bin/env python3
"""Static localisation checks. Exit code 1 on any failure."""
import re, sys, glob, os
import xml.etree.ElementTree as ET
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
AR = re.compile(r'[\u0600-\u06FF]')
PH = re.compile(r'%(?:\d+\$)?[sd]|%%')
fails = []
def load(p):
    t = ET.parse(p).getroot()
    s = {e.get('name'): ''.join(e.itertext()) for e in t.findall('string')}
    pl = {e.get('name'): {i.get('quantity'): ''.join(i.itertext()) for i in e.findall('item')} for e in t.findall('plurals')}
    return s, pl
en_s, en_p = load(f'{root}/res/values/strings.xml')
ar_s, ar_p = load(f'{root}/res/values-ar/strings.xml')
if set(en_s) != set(ar_s): fails.append(f'string keys differ: {sorted(set(en_s) ^ set(ar_s))[:10]}')
if set(en_p) != set(ar_p): fails.append('plural keys differ')
def phs(t): return sorted(x if '$' not in x else x.split('$')[0] + '$' + x[-1] for x in PH.findall(t))
for k in en_s:
    if k in ar_s and phs(en_s[k]) != phs(ar_s[k]): fails.append(f'placeholder mismatch in {k}: {en_s[k]!r} vs {ar_s[k]!r}')
    if AR.search(en_s[k]) and k not in ('s159', 's299', 's300'): fails.append(f'Arabic text in English value {k}: {en_s[k]!r}')
    if not AR.search(ar_s.get(k, '')) and not re.fullmatch(r'[\W\d_]*', ar_s.get(k, '')) : fails.append(f'no Arabic in Arabic value {k}: {ar_s.get(k)!r}')
for k in en_p:
    for q, t in en_p[k].items():
        if AR.search(t): fails.append(f'Arabic in English plural {k}')
    if 'other' not in en_p[k] or 'other' not in ar_p.get(k, {}): fails.append(f'plural {k} lacks other')
# no hard-coded Arabic left in code (the language picker names are intentionally native)
ALLOW = ('"اللغة · Language"', '"العربية"')
for f in glob.glob(f'{root}/src/com/temzit/books/*.java'):
    for i, l in enumerate(open(f, encoding='utf8'), 1):
        c = l.split('//')[0]
        if AR.search(c) and not l.strip().startswith(('*', '/*')) and not any(a in c for a in ALLOW):
            fails.append(f'hard-coded Arabic {os.path.basename(f)}:{i}')
# every R.string / R.plurals used in code exists
used = set()
for f in glob.glob(f'{root}/src/com/temzit/books/*.java'):
    t = open(f, encoding='utf8').read()
    used |= set(re.findall(r'R\.string\.(\w+)', t)); 
    for p in re.findall(r'R\.plurals\.(\w+)', t):
        if p not in en_p: fails.append(f'missing plural {p}')
for u in used:
    if u not in en_s and not u.startswith(('app_',)): fails.append(f'missing string {u}')
print(f'{len(en_s)} strings, {len(en_p)} plurals checked, {len(fails)} failure(s)')
for f in fails: print('FAIL', f)
sys.exit(1 if fails else 0)
