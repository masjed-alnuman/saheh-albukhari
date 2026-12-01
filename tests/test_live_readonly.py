#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""اختبار حي غير مُدمّر لموقع «مجلس رواية صحيح البخاري».

- يقرأ الموقع المنشور والخادم فقط، وكل طلبات الكتابة مرفوضة قصداً.
- لا يطبع المفتاح ولا بصمته ولا أي بيانات طلاب.
- Python 3.8+ بلا أي حزم خارجية.

الاستخدام:
    python tests\\test_live_readonly.py
"""

from __future__ import print_function

import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SITE = os.environ.get('BUKHARI_SITE', 'https://masjed-alnuman.github.io/saheh-albukhari/').strip()
if not SITE.endswith('/'):
    SITE += '/'
TIMEOUT = 60
APP_VERSION = '4.0.0'
HEX64 = re.compile(r'\b[0-9a-fA-F]{64}\b')
HEX64_FULL = re.compile(r'^[0-9a-fA-F]{64}$')

PASSED = 0
FAILED = 0
SKIPPED = 0
SECRETS = []


def _utf8_stdout():
    try:
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    except Exception:
        pass


def scrub(text):
    """إخفاء أي سر أو بصمة قبل الطباعة."""
    out = str(text)
    for value in SECRETS:
        if value:
            out = out.replace(value, '<محجوب>')
    out = HEX64.sub('<بصمة>', out)
    return out


def say(kind, name, detail=''):
    line = '[%s] %s' % (kind, name)
    if detail:
        line += ' — ' + scrub(detail)
    print(line)


def ok(name, condition, detail=''):
    global PASSED, FAILED
    if condition:
        PASSED += 1
        say('PASS', name, detail)
        return True
    FAILED += 1
    say('FAIL', name, detail)
    return False


def skip(name, detail=''):
    global SKIPPED
    SKIPPED += 1
    say('SKIP', name, detail)


def ok_call(name, func):
    """تشغيل فحص قد يفشل بسبب الشبكة دون إسقاط السكربت."""
    try:
        return ok(name, func())
    except Exception as exc:  # noqa: BLE001 - نريد تقريراً لا traceback
        return ok(name, False, '%s: %s' % (type(exc).__name__, exc))


def http_get(url, timeout=TIMEOUT):
    req = urllib.request.Request(url, headers={
        'User-Agent': 'bukhari-readonly-test/1.0',
        'Cache-Control': 'no-cache',
    })
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read().decode('utf-8', 'replace')


def http_post(url, body, timeout=TIMEOUT):
    data = json.dumps(body).encode('utf-8')
    req = urllib.request.Request(url, data=data, headers={
        'User-Agent': 'bukhari-readonly-test/1.0',
        'Content-Type': 'text/plain;charset=utf-8',
    })
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read().decode('utf-8', 'replace')


def resolve_webhook():
    env = (os.environ.get('BUKHARI_WEBHOOK') or '').strip()
    if env:
        SECRETS.append(env)
        return env
    path = os.path.join(ROOT, 'index.html')
    with open(path, 'r', encoding='utf-8') as fh:
        html = fh.read()
    match = re.search(r"const\s+DEFAULT_WEBHOOK\s*=\s*'([^']+)'", html)
    if not match:
        raise RuntimeError('لم أجد DEFAULT_WEBHOOK في index.html، ولم يُضبط BUKHARI_WEBHOOK')
    url = match.group(1).strip()
    SECRETS.append(url)
    return url


def resolve_admin_hash():
    """بصمة المفتاح من البيئة أو من الملف السري المحلي. تُعاد للمقارنة فقط، ولا تُطبع."""
    env = (os.environ.get('BUKHARI_ADMIN_HASH') or '').strip()
    if env:
        if not HEX64_FULL.match(env):
            raise RuntimeError('BUKHARI_ADMIN_HASH ليس بصمة SHA-256 من 64 حرفاً hex')
        SECRETS.append(env.lower())
        return env.lower()
    path = os.path.join(ROOT, '_tools', '.secrets', 'admin-token.txt')
    if not os.path.isfile(path):
        return None
    with open(path, 'r', encoding='utf-8', errors='replace') as fh:
        found = HEX64.findall(fh.read())
    if not found:
        return None
    value = found[0].lower()
    SECRETS.append(value)
    return value


def api_get(webhook, params):
    query = dict(params)
    query['_'] = '%d%s' % (int(time.time() * 1000), str(time.time_ns())[-4:])
    url = webhook + '?' + urllib.parse.urlencode(query)
    return json.loads(http_get(url))


def api_post(webhook, body):
    return json.loads(http_post(webhook, body))


def check_live_site():
    print('\n== الموقع المنشور ==')
    html = http_get(SITE + 'index.html')
    ok('الموقع: VERSION %s' % APP_VERSION, ("const VERSION = '%s';" % APP_VERSION) in html)
    ok('الموقع: وسم CSP موجود',
       'http-equiv="Content-Security-Policy"' in html and "default-src 'self'" in html)
    ok('الموقع: لا يحتوي SCRIPT_CODE', 'SCRIPT_CODE' not in html)
    ok('الموقع: لا يحتوي ADMIN_TOKEN_HASH', 'ADMIN_TOKEN_HASH' not in html)
    ok('الموقع: لا يحتوي ADMIN_PASS_HASH', 'ADMIN_PASS_HASH' not in html)
    leaks = HEX64.findall(html)
    ok('الموقع: لا بصمات 64-hex', not leaks, '%d بصمة' % len(leaks))

    xlsx = http_get(SITE + 'vendor/xlsx.full.min.js')
    ok('vendor: xlsx 0.20.3',
       re.search(r'version\s*[=:]\s*["\']0\.20\.3["\']', xlsx) is not None)


def check_server(webhook):
    print('\n== الخادم: قراءة فقط ==')
    ping = api_get(webhook, {'action': 'ping'})
    ok('ping: ok', ping.get('ok') is True)
    ok('ping: بناء %s' % APP_VERSION, str(ping.get('build') or '').startswith(APP_VERSION),
       'build=' + str(ping.get('build')))

    admin_hash = resolve_admin_hash()

    print('\n== الخادم: حماية قراءة الحالة ==')
    pub = api_get(webhook, {'action': 'state'})
    ok('state بلا مفتاح -> unauthorized',
       pub.get('ok') is False and pub.get('error') == 'unauthorized',
       'error=' + str(pub.get('error')))
    ok('state بلا مفتاح لا يكشف السجل', 'state' not in pub)

    v = ''
    if not admin_hash:
        skip('state: قراءة بمفتاح الإدارة', 'لا بصمة متاحة (BUKHARI_ADMIN_HASH أو _tools/.secrets/admin-token.txt)')
        skip('state: عدّادات students/weeks', 'لا بصمة متاحة')
        skip('state: unchanged مع v الحالي', 'لا بصمة متاحة')
    else:
        state = api_get(webhook, {'action': 'state', 'h': admin_hash})
        ok('state: ok', state.get('ok') is True)
        ok('state: hasToken', state.get('hasToken') is True)
        ok('state: tzOffset = 180', state.get('tzOffset') == 180,
           'tzOffset=' + str(state.get('tzOffset')))
        ok('state: حقل lastPushId', 'lastPushId' in state)
        inner = state.get('state') if isinstance(state.get('state'), dict) else {}
        students = inner.get('students') if isinstance(inner.get('students'), list) else None
        weeks = inner.get('weeks') if isinstance(inner.get('weeks'), list) else None
        counts_ok = students is not None and weeks is not None
        ok('state: عدّادات students/weeks', counts_ok,
           '%d طالب، %d أسبوع' % (len(students or []), len(weeks or [])))

        v = str(state.get('v') or '')
        ok('state: v غير فارغ', bool(v), 'طول v=%d' % len(v))
        if v:
            unchanged = api_get(webhook, {'action': 'state', 'h': admin_hash, 'v': v})
            ok('state: unchanged مع v الحالي', unchanged.get('unchanged') is True)
            ok('state: نفس v عند unchanged', str(unchanged.get('v')) == v)
        else:
            skip('state: unchanged مع v الحالي', 'لا يوجد v')

    print('\n== الخادم: التحقق من البصمة ==')
    if admin_hash:
        good = api_get(webhook, {'action': 'verify', 'h': admin_hash})
        ok('verify: البصمة الصحيحة ترجع ok', good.get('ok') is True)
    else:
        skip('verify: البصمة الصحيحة ترجع ok',
             'لا بصمة متاحة (BUKHARI_ADMIN_HASH أو _tools/.secrets/admin-token.txt)')
    wrong = api_get(webhook, {'action': 'verify', 'h': '0' * 64})
    ok('verify: بصمة خاطئة 64-hex ترجع false', wrong.get('ok') is False)

    print('\n== الخادم: فحوص أمان لا تُغيّر شيئاً ==')
    status = api_get(webhook, {'action': 'status'})
    ok('GET status -> not-found',
       status.get('ok') is False and status.get('error') == 'not-found',
       'error=' + str(status.get('error')))

    setpass = api_post(webhook, {
        'action': 'setAdminPass',
        'currentPass': 'wrong-' + 'x' * 10,
        'newPass': '',
    })
    ok('setAdminPass (حالي خاطئ/جديد فارغ) -> not-found أو unauthorized',
       setpass.get('ok') is False and setpass.get('error') in ('not-found', 'unauthorized'),
       'error=' + str(setpass.get('error')))

    save = api_post(webhook, {'action': 'save'})
    ok('save بلا مفتاح -> unauthorized',
       save.get('ok') is False and save.get('error') == 'unauthorized',
       'error=' + str(save.get('error')))

    for action in ('checkin', 'checkout'):
        res = api_post(webhook, {
            'action': action,
            'studentId': '__no_such_student_readonly_test__',
            'at': 0,
            'eventId': '',
            'clientId': 'readonly-test',
        })
        ok('%s أُزيل -> not-found' % action,
           res.get('ok') is False and res.get('error') == 'not-found',
           'error=' + str(res.get('error')))

    print('\n== لا تغيير في بيانات الإنتاج ==')
    if v and admin_hash:
        after = api_get(webhook, {'action': 'state', 'h': admin_hash})
        ok('v بعد كل الفحوص لم يتغيّر', str(after.get('v')) == v,
           'v=' + str(after.get('v')))
    else:
        skip('v بعد كل الفحوص لم يتغيّر', 'لا يوجد v مرجعي')


def main():
    _utf8_stdout()
    print('اختبار حي غير مُدمّر — مجلس رواية صحيح البخاري')
    try:
        webhook = resolve_webhook()
        check_live_site()
        check_server(webhook)
    except Exception as exc:  # noqa: BLE001
        ok('تشغيل الاختبار', False, '%s: %s' % (type(exc).__name__, exc))

    print('\nالنتيجة: %d نجح، %d فشل، %d متخطى' % (PASSED, FAILED, SKIPPED))
    if FAILED:
        print('FAIL')
        return 1
    print('PASS')
    return 0


if __name__ == '__main__':
    sys.exit(main())
