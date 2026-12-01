#!/usr/bin/env python3
"""Helpers for the emulator UI test: read uiautomator dumps, tap by text, assert language and direction."""
import re, sys, subprocess, xml.etree.ElementTree as ET, time, os
AR = re.compile(r'[\u0600-\u06FF]')
def sh(*a): return subprocess.run(['adb', *a], capture_output=True, text=True).stdout
def dump(path):
    sh('shell', 'uiautomator', 'dump', '/sdcard/ui.xml'); sh('pull', '/sdcard/ui.xml', path)
    return ET.parse(path).getroot()
def nodes(root):
    out = []
    for n in root.iter('node'):
        b = re.findall(r'\d+', n.get('bounds'))
        x1, y1, x2, y2 = map(int, b)
        out.append(dict(text=n.get('text') or '', desc=n.get('content-desc') or '', x1=x1, y1=y1, x2=x2, y2=y2, cx=(x1 + x2) // 2, cy=(y1 + y2) // 2))
    return out
def find(root, text):
    for n in nodes(root):
        if n['text'] == text: return n
def tap(root, text):
    n = find(root, text)
    if not n: return False
    sh('shell', 'input', 'tap', str(n['cx']), str(n['cy'])); time.sleep(1.5); return True
def shot(name): sh('shell', 'screencap', '-p', '/sdcard/s.png'); sh('pull', '/sdcard/s.png', name)

def wait_focus(pkg, timeout=60):
    """Wait until the given package owns the window focus (a slow CI emulator can lag for many seconds)."""
    t = time.time()
    while time.time() - t < timeout:
        if pkg in sh('shell', 'dumpsys', 'window').split('mCurrentFocus', 1)[-1][:200]: time.sleep(2); return True
        time.sleep(2)
    return False
def wait_for(pred, path, timeout=45):
    """Poll uiautomator dumps until pred(root) is truthy; returns the last root."""
    t = time.time(); r = None
    while time.time() - t < timeout:
        try: r = dump(path)
        except Exception: time.sleep(2); continue
        if pred(r): return r
        time.sleep(2)
    return r
