#!/usr/bin/env python3
"""Emulator UI test. Usage: run_ui.py <device-label> <expect-rail:0|1> <rotations e.g. 0 or 0,1> <outdir>
Runs the installed debuggable app in Arabic and English, takes real screenshots, and asserts language,
layout direction and navigation mode from the live view hierarchy."""
import sys, os, time, re, subprocess
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from ui_check import *
dev, expect_rail, rots, out = sys.argv[1], sys.argv[2] == '1', sys.argv[3].split(','), sys.argv[4]
os.makedirs(out, exist_ok=True)
PKG = 'com.temzit.books'
HERE = os.path.dirname(os.path.abspath(__file__))
NAV = {'en': ['Home', 'Shelves', 'Favorites', 'Settings'], 'ar': ['الرئيسية', 'الرفوف', 'المفضلة', 'الإعدادات']}
res = []
def check(ok, msg): res.append(('PASS ' if ok else 'FAIL ') + msg); print(res[-1])
def note(msg): res.append('NOTE ' + msg); print(res[-1])
import shlex
def ra(cmd): return subprocess.run(['adb', 'shell', 'run-as ' + PKG + ' sh -c ' + shlex.quote(cmd)], capture_output=True, text=True)   # adb re-parses the line on the device, so quote it as one argument
sh('shell', 'settings', 'put', 'global', 'window_animation_scale', '0'); sh('shell', 'settings', 'put', 'global', 'transition_animation_scale', '0')
sh('shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0')
sh('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
sh('shell', 'input', 'keyevent', '3'); time.sleep(20)   # warm-up: let the launcher settle on a cold CI emulator
sh('shell', 'settings', 'put', 'system', 'user_rotation', '0'); time.sleep(2)
_m = re.search(r'(\d+)x(\d+)', sh('shell', 'wm', 'size'))
NATURAL_LAND = bool(_m) and int(_m.group(1)) > int(_m.group(2))
sh('shell', 'am', 'start', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-n', PKG + '/.MainActivity'); wait_focus(PKG, 90); sh('shell', 'am', 'force-stop', PKG)
ra('mkdir -p files shared_prefs')
subprocess.run('adb exec-in run-as %s sh -c "cat > files/sample.pdf" < %s/sample.pdf' % (PKG, HERE), shell=True)
_t = ra('echo ok > files/.probe && cat files/.probe && ls shared_prefs files')
check(_t.stdout.startswith('ok'), 'test setup: run-as can write into the app data (%s)' % (_t.stderr.strip()[:80],))
_t2 = ra("sqlite3 databases/qari.db \"DELETE FROM books WHERE uri LIKE '%%/sample.pdf'; INSERT INTO books(uri,name,pages,last_opened,added,fname) VALUES ('file:///data/data/%s/files/sample.pdf','12345',3,1,1,'sample.pdf')\"" % PKG)
check(_t2.returncode == 0, 'test setup: a readable book is seeded on the home screen (%s)' % ((_t2.stderr or _t2.stdout).strip()[:80],))
INTRO = {'en': ['Your PDF library', 'Comfortable reading', 'Highlights, bookmarks and notes', 'Organize and track your progress'],
         'ar': ['مكتبتك من ملفات PDF', 'قراءة مريحة', 'تمييزات وعلامات وملاحظات', 'نظّم وتابع تقدمك']}
BTN = {'en': ('', 'Next', 'Get started', 'Skip'), 'ar': ('', 'التالي', 'ابدأ', 'تخطي')}
def intro_run(tag, lang, prefs):
    sh('shell', 'settings', 'put', 'system', 'user_rotation', '0'); sh('shell', 'wm', 'user-rotation', 'lock', '0'); sh('shell', 'am', 'force-stop', PKG)
    ra('rm -f shared_prefs/reader.xml')
    if prefs: ra('echo \'<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map>%s</map>\' > shared_prefs/reader.xml' % prefs)
    sh('shell', 'am', 'start', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-n', PKG + '/.MainActivity'); wait_focus(PKG, 60)
    bk, nx, st, sk = BTN[lang]
    for i in range(4):
        wait_for(lambda r: find(r, INTRO[lang][i]) is not None, f'{out}/tmp.xml', 40)
        r = dump(f'{out}/{tag}-intro{i + 1}.xml'); shot(f'{out}/{tag}-intro{i + 1}.png')
        check(find(r, INTRO[lang][i]) is not None, f'{tag}: welcome step {i + 1} shows its title in {lang}')
        if i == 3: check(find(r, st) is not None and find(r, sk) is None, f'{tag}: last step shows the start button and no skip')
        if i == 0:
            # swipe toward the next page: leftwards in English (LTR), rightwards in Arabic (RTL)
            W = max(n['x2'] for n in nodes(r)); y = str(max(n['y2'] for n in nodes(r)) // 2)
            a, b = (str(int(W * .8)), str(int(W * .2))) if lang == 'en' else (str(int(W * .2)), str(int(W * .8)))
            sh('shell', 'input', 'swipe', a, y, b, y, '200'); wait_for(lambda r: find(r, INTRO[lang][1]) is not None, f'{out}/tmp.xml', 15)
            r2 = dump(f'{out}/{tag}-intro1-swiped.xml'); shot(f'{out}/{tag}-intro1-swiped.png')
            check(find(r2, INTRO[lang][1]) is not None, f'{tag}: swiping toward the next page moves to step 2 ({"leftwards" if lang == "en" else "rightwards"})')
            # swipe back the other way
            sh('shell', 'input', 'swipe', b, y, a, y, '200'); wait_for(lambda r: find(r, INTRO[lang][0]) is not None, f'{out}/tmp.xml', 15)
            check(find(dump(f'{out}/tmp.xml'), INTRO[lang][0]) is not None, f'{tag}: swiping the other way returns to step 1')
        if i == 0: check(find(r, sk) is not None and find(r, nx) is not None, f'{tag}: first step shows skip and next')
        if not tap(r, nx if i < 3 else st): check(False, f'{tag}: could not advance from step {i + 1}')
    wait_for(lambda r: all(find(r, t) for t in NAV[lang]), f'{out}/tmp.xml', 40)
    r = dump(f'{out}/{tag}-after-intro.xml'); shot(f'{out}/{tag}-after-intro.png')
    check(all(find(r, t) for t in NAV[lang]), f'{tag}: after the tour the home screen is shown in {lang}')
    sh('shell', 'am', 'force-stop', PKG); sh('shell', 'am', 'start', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-n', PKG + '/.MainActivity'); wait_focus(PKG, 60)
    wait_for(lambda r: all(find(r, t) for t in NAV[lang]) or find(r, INTRO[lang][0]), f'{out}/tmp.xml', 40); time.sleep(3)
    r = dump(f'{out}/{tag}-relaunch.xml')
    check(find(r, INTRO[lang][0]) is None and all(find(r, t) for t in NAV[lang]), f'{tag}: the tour is not shown again on the next launch')
    sh('shell', 'am', 'force-stop', PKG)
# first run, no saved choice, English system language: English tour; then Arabic tour (explicit choice)
intro_run(f'{dev}-firstrun-default', 'en', '')
intro_run(f'{dev}-firstrun-ar', 'ar', '<int name="lang" value="0" />')
def force_rotation(rot, want_land):
    """Force and verify the emulator rotation. A wm lock sent mid-transition can be dropped,
    so set the setting, free, lock, then confirm the real screen bounds and retry."""
    for attempt in range(8):
        sh('shell', 'settings', 'put', 'system', 'user_rotation', rot)
        sh('shell', 'wm', 'user-rotation', 'free'); time.sleep(1)
        sh('shell', 'wm', 'user-rotation', 'lock', rot); time.sleep(3)
        ns = nodes(dump(f'{out}/tmp.xml'))
        if ns and (max(n['x2'] for n in ns) > max(n['y2'] for n in ns)) == want_land:
            return True
    return False
for rot in rots:
    for lang, val in (('en', 1), ('ar', 0)):
        tag = f'{dev}-{"land" if rot == "1" else "port"}-{lang}'
        want_land = ((rot == '0') == NATURAL_LAND)   # phones rotate too since 5.18
        if not force_rotation(rot, want_land): note(f'{tag}: emulator rotation could not be verified after 8 attempts')
        ok_orient = False
        for attempt in range(3):
            sh('shell', 'am', 'force-stop', PKG)
            ra('echo \'<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><boolean name="intro_done" value="true" /><int name="lang" value="%d" /></map>\' > shared_prefs/reader.xml' % val)
            sh('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'file:///data/data/%s/files/sample.pdf' % PKG, '-t', 'application/pdf', '-n', PKG + '/.MainActivity')
            wait_focus(PKG, 60); time.sleep(5)
            r = dump(f'{out}/{tag}-1-first.xml'); shot(f'{out}/{tag}-1-first.png')
            ns0 = nodes(r)
            W = max(n['x2'] for n in ns0); H = max(n['y2'] for n in ns0)
            if (W > H) == want_land: ok_orient = True; break
            note(f'{tag}: launch came up {W}x{H}, expected {"landscape" if want_land else "portrait"} - re-forcing rotation and relaunching (attempt {attempt + 1})')
            force_rotation(rot, want_land)
            d0 = ra('tail -4 files/diag.txt 2>/dev/null'); note(f'{tag}: diag ' + (d0.stdout.strip().replace(chr(10), ' | ') or 'EMPTY'))
        txt = [n['text'] for n in ns0 if n['text']]
        note(f'{tag}: first screen texts = {txt[:12]}')
        is_tab = expect_rail
        check(ok_orient, f'{tag}: screen is {"landscape" if W > H else "portrait"} ({W}x{H}); expected {"landscape" if want_land else "portrait"} (rotation follows the system setting)')
        sh('shell', 'input', 'keyevent', '4'); wait_for(lambda r: all(find(r, t) for t in NAV[lang]), f'{out}/tmp.xml', 30)
        r = dump(f'{out}/{tag}-2-home.xml'); shot(f'{out}/{tag}-2-home.png')
        ns = nodes(r); labels = {n['text']: n for n in ns if n['text']}
        navs = [labels.get(t) for t in NAV[lang]]
        check(all(navs), f'{tag}: all four navigation labels present in {lang}')
        if all(navs):
            horizontal = abs(navs[0]['cy'] - navs[3]['cy']) < abs(navs[0]['cx'] - navs[3]['cx'])
            exp_rail = expect_rail or want_land
            check(horizontal != exp_rail, f'{tag}: navigation is a {"bottom bar" if horizontal else "side rail"} (expected {"side rail" if exp_rail else "bottom bar"})')
            if horizontal:
                home_left = navs[0]['cx'] < navs[3]['cx']
                check(home_left == (lang == 'en'), f'{tag}: bottom bar order is {"left-to-right" if home_left else "right-to-left"} (expected {"LTR" if lang == "en" else "RTL"})')
            else:
                note(f'{tag}: rail on the {"left" if navs[0]["cx"] < 400 else "right"} side (x={navs[0]["cx"]})')
        if lang == 'en':
            bad = [n['text'] for n in ns if AR.search(n['text']) and n['text'] not in ('العربية',) and len(n['text']) > 1 and 'مكتبة' != n['text']]
            check(not bad, f'{tag}: no Arabic text on the home screen in English mode {bad[:5]}')
        else:
            lat = [n['text'] for n in ns if re.search(r'[A-Za-z]{4,}', n['text']) and n['text'] not in ('English', 'sample', 'Language')]
            check(not lat, f'{tag}: no English words on the home screen in Arabic mode {lat[:5]}')
        sw = max(n['x2'] for n in ns); 
        for i, t in enumerate(NAV[lang][1:], 1):
            if tap(dump(f'{out}/tmp.xml'), t):
                dump(f'{out}/{tag}-3-tab{i}.xml'); shot(f'{out}/{tag}-3-tab{i}.png')
            else: note(f'{tag}: tab {t} not found')
        # settings: scroll and shoot
        for k in (1, 2):
            sh('shell', 'input', 'swipe', str(sw // 2), '1500' if rot == '0' else '800', str(sw // 2), '500'); time.sleep(1)
            r = dump(f'{out}/{tag}-4-settings{k}.xml'); shot(f'{out}/{tag}-4-settings{k}.png')
            if lang == 'en':
                ns2 = nodes(r)
                bad = [n['text'] for n in ns2 if AR.search(n['text']) and n['text'] not in ('العربية', 'اللغة · Language') and len(n['text']) > 1]
                check(not bad, f'{tag}: no Arabic text on settings page {k} in English mode {bad[:5]}')
        if lang == 'ar':
            for _k in range(8):   # scroll up until the language card is on screen
                if find(dump(f'{out}/tmp.xml'), 'English'): break
                sh('shell', 'input', 'swipe', str(sw // 2), '500', str(sw // 2), '1500'); time.sleep(1)
            if tap(dump(f'{out}/tmp.xml'), 'English'):
                r = dump(f'{out}/{tag}-5-switched.xml'); shot(f'{out}/{tag}-5-switched.png')
                check(find(r, 'Settings') is not None and find(r, 'Home') is not None, f'{tag}: choosing English in Settings switches the live UI to English')
            else: check(False, f'{tag}: the English choice was not found in Settings')

def nav_orientation(tag, lang, r, exp_rail):
    ns = nodes(r); labels = {n['text']: n for n in ns if n['text']}
    navs = [labels.get(t) for t in NAV[lang]]
    if not all(navs): check(False, f'{tag}: all four navigation labels present in {lang}'); return
    horizontal = abs(navs[0]['cy'] - navs[3]['cy']) < abs(navs[0]['cx'] - navs[3]['cx'])
    check(horizontal != exp_rail, f'{tag}: navigation is a {"bottom bar" if horizontal else "side rail"} (expected {"side rail" if exp_rail else "bottom bar"})')
# live rotation with the app in the foreground (his real path): the layout must adapt without a relaunch
if '1' in rots:
    for lang, val in (('en', 1), ('ar', 0)):
        tag = f'{dev}-live-{lang}'
        force_rotation('0', NATURAL_LAND)
        sh('shell', 'am', 'force-stop', PKG)
        ra('echo \'<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><boolean name="intro_done" value="true" /><int name="lang" value="%d" /></map>\' > shared_prefs/reader.xml' % val)
        sh('shell', 'am', 'start', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-n', PKG + '/.MainActivity')
        wait_focus(PKG, 60); time.sleep(4)
        wait_for(lambda r: all(find(r, t) for t in NAV[lang]), f'{out}/tmp.xml', 30)
        r = dump(f'{out}/{tag}-1-first.xml'); shot(f'{out}/{tag}-1-first.png')
        nav_orientation(tag + ' (natural orientation, fresh launch)', lang, r, expect_rail or NATURAL_LAND)
        ra(': > files/diag.txt')
        force_rotation('1', not NATURAL_LAND); time.sleep(3)   # the app keeps running and must re-layout itself
        r = dump(f'{out}/{tag}-2-rotated.xml'); shot(f'{out}/{tag}-2-rotated.png')
        nav_orientation(tag + ' (rotated live)', lang, r, expect_rail or not NATURAL_LAND)
        d = ra('cat files/diag.txt 2>/dev/null | tail -12')
        note(f'{tag}: diag ' + (d.stdout.strip().replace(chr(10), ' | ') or 'EMPTY'))
        # his 5.19 bug path: rotated live at home, open a book, come back - the landscape layout must survive the return
        r = dump(f'{out}/tmp.xml')
        card = [n for n in nodes(r) if n['text'].startswith('Page ') or n['text'].startswith('صفحة ')]
        if card and tap(r, card[0]['text']):
            wait_for(lambda r: not all(find(r, t) for t in NAV[lang]), f'{out}/tmp.xml', 20); time.sleep(2)
            r = dump(f'{out}/{tag}-6-reader.xml'); shot(f'{out}/{tag}-6-reader.png')
            check(not all(find(r, t) for t in NAV[lang]), f'{tag}: the book opened in the reader')
            sh('shell', 'input', 'keyevent', '4'); time.sleep(2)
            wait_for(lambda r: all(find(r, t) for t in NAV[lang]), f'{out}/tmp.xml', 20)
            r = dump(f'{out}/{tag}-7-back.xml'); shot(f'{out}/{tag}-7-back.png')
            nav_orientation(tag + ' (back from the reader, still rotated)', lang, r, expect_rail or not NATURAL_LAND)
            # 5.21: the home scroller must span the whole screen in landscape and the shelf tiles below the card must be reachable
            ns_all = nodes(r); Hs = max(n['y2'] for n in ns_all); Ws = max(n['x2'] for n in ns_all)
            svs = [n for n in r.iter('node') if n.get('class', '').endswith('ScrollView')]
            sv_b = [int(x) for x in re.findall(r'\d+', svs[0].get('bounds'))] if svs else None
            check(sv_b is not None and sv_b[3] >= Hs * 0.9, f'{tag}: the home scroller reaches the bottom of the screen (scroller bottom {sv_b[3] if sv_b else None} of {Hs})')
            tile_txt = {'en': 'Create a shelf', 'ar': 'أنشئ رفًا'}[lang]
            for _k in range(4):
                if find(dump(f'{out}/tmp.xml'), tile_txt): break
                sh('shell', 'input', 'swipe', str(Ws // 2), str(int(Hs * 0.8)), str(Ws // 2), str(int(Hs * 0.25)), '300'); time.sleep(1)
            r = dump(f'{out}/{tag}-8-scrolled.xml'); shot(f'{out}/{tag}-8-scrolled.png')
            t8 = find(r, tile_txt)
            check(t8 is not None and t8['y2'] < Hs * 0.97, f'{tag}: the shelf tiles can be scrolled fully into view in landscape')
        else:
            check(False, f'{tag}: the continue-reading card was not found on the rotated home screen')
# mixed-language content: a shelf whose NAME is in the other script must stay start-aligned with the app layout direction
def mixed_run(lang, name):
    tag = f'{dev}-mixed-{lang}'
    sh('shell', 'settings', 'put', 'system', 'user_rotation', '0'); sh('shell', 'wm', 'user-rotation', 'lock', '0'); sh('shell', 'am', 'force-stop', PKG)
    ra('echo \'<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><boolean name="intro_done" value="true" /><int name="lang" value="%d" /></map>\' > shared_prefs/reader.xml' % (0 if lang == 'ar' else 1))
    hexname = name.encode('utf-8').hex()
    r = ra("sqlite3 databases/qari.db \"INSERT INTO shelves(name,pos,icon) VALUES (CAST(X'%s' AS TEXT),99,0)\"" % hexname)
    check(r.returncode == 0, f'{tag}: test setup: shelf with a {"Latin" if lang == "ar" else "Arabic"} name inserted ({(r.stderr or r.stdout).strip()[:80]})')
    sh('shell', 'am', 'start', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-n', PKG + '/.MainActivity'); wait_focus(PKG, 60)
    wait_for(lambda r: all(find(r, t) for t in NAV[lang]), f'{out}/tmp.xml', 40)
    tap(dump(f'{out}/tmp.xml'), NAV[lang][1]); time.sleep(2)
    r = wait_for(lambda r: find(r, name) is not None, f'{out}/tmp.xml', 20); shot(f'{out}/{tag}-shelves.png'); dump(f'{out}/{tag}-shelves.xml')
    nm = find(r, name)
    if not nm: check(False, f'{tag}: shelf name "{name}" visible on the Shelves screen'); return
    below = [n for n in nodes(r) if re.search(r'\d', n['text']) and n['text'] != name and nm['cy'] < n['cy'] < nm['cy'] + 130 and abs(n['x1'] - nm['x1']) < 400]
    cnt = min(below, key=lambda n: n['cy'] - nm['cy']) if below else None
    check(cnt is not None, f'{tag}: the book count sits under the shelf name')
    if cnt:
        edge = 'left' if lang == 'en' else 'right'
        same = abs(nm['x1'] - cnt['x1']) < 40 if lang == 'en' else abs(nm['x2'] - cnt['x2']) < 40
        check(same, f'{tag}: shelf name and its book count share the {edge} (start) edge: name x={nm["x1"]}..{nm["x2"]}, count x={cnt["x1"]}..{cnt["x2"]}')
    sh('shell', 'am', 'force-stop', PKG)
# statistics: a reading-log day with an impossible month (what a hand-edited or damaged backup can carry)
# must not crash the screen
STATS_BTN = {'en': 'Statistics', 'ar': 'الإحصاءات'}
STATS_TITLE = {'en': 'Reading statistics', 'ar': 'إحصاءات القراءة'}
def stats_run(lang):
    tag = f'{dev}-stats-{lang}'
    SETTINGS_MARK = {'en': 'Appearance', 'ar': 'المظهر'}
    sh('shell', 'settings', 'put', 'system', 'user_rotation', '0'); sh('shell', 'wm', 'user-rotation', 'lock', '0'); sh('shell', 'am', 'force-stop', PKG)
    ra('echo \'<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><boolean name="intro_done" value="true" /><int name="lang" value="%d" /></map>\' > shared_prefs/reader.xml' % (0 if lang == 'ar' else 1))
    r0 = ra("sqlite3 databases/qari.db \"DELETE FROM reading_log; INSERT INTO reading_log(day,secs,pages) VALUES ('2026-13-05',900,12),('2026-00-09',60,1);\"")
    check(r0.returncode == 0, f'{tag}: test setup: impossible reading-log days written ({(r0.stderr or r0.stdout).strip()[:80]})')
    def open_settings():
        """From the home screen: tap the settings tab and wait until the settings page is really showing."""
        sh('shell', 'am', 'start', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-n', PKG + '/.MainActivity')
        wait_focus(PKG, 60)
        if not wait_for(lambda r: all(find(r, t) for t in NAV[lang]), f'{out}/tmp.xml', 40): return False
        tap(dump(f'{out}/tmp.xml'), NAV[lang][3])
        wait_for(lambda r: find(r, SETTINGS_MARK[lang]) is not None, f'{out}/tmp.xml', 30)
        return find(dump(f'{out}/tmp.xml'), SETTINGS_MARK[lang]) is not None
    ok = open_settings()
    if not ok: ok = open_settings()   # a tap during the first frame can land on the wrong tab: try once more
    check(ok, f'{tag}: the settings page opened')
    if not ok: return
    r = dump(f'{out}/{tag}-1-settings.xml')
    W = max(n['x2'] for n in nodes(r)); H = max(n['y2'] for n in nodes(r))
    for _k in range(12):   # small steps, and stop only when the button sits clear of the floating navigation bar:
        r = dump(f'{out}/tmp.xml')   # a button scrolled under the bar swallows the tap into a tab instead
        n = find(r, STATS_BTN[lang])
        if n is not None and n['cy'] < H - 220: break
        sh('shell', 'input', 'swipe', str(W // 2), str(int(H * 0.72)), str(W // 2), str(int(H * 0.45)), '500'); time.sleep(2)
    if not tap(dump(f'{out}/tmp.xml'), STATS_BTN[lang]):
        check(False, f'{tag}: the {STATS_BTN[lang]} button was not found in Settings'); return
    r = wait_for(lambda r: find(r, STATS_TITLE[lang]) is not None, f'{out}/tmp.xml', 25)
    shot(f'{out}/{tag}-2-statistics.png'); dump(f'{out}/{tag}-2-statistics.xml')
    pid = sh('shell', 'pidof', PKG).strip()   # the process must still be there: a crash takes it away
    check(pid != '' and find(r, STATS_TITLE[lang]) is not None,
          f'{tag}: the statistics screen opens with a damaged reading-log day (process {pid or "gone"}, title={find(r, STATS_TITLE[lang]) is not None})')
    check(find(r, {'en': 'This week', 'ar': 'هذا الأسبوع'}[lang]) is not None, f'{tag}: the weekly card is rendered')
    sh('shell', 'am', 'force-stop', PKG)
stats_run('en')
stats_run('ar')
mixed_run('en', 'اللغة العربية')
mixed_run('ar', 'Novels')
open(f'{out}/results.txt', 'w').write('\n'.join(res) + '\n')
sys.exit(1 if any(x.startswith('FAIL') for x in res) else 0)
