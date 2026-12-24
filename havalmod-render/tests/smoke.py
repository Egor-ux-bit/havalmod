"""Дымовой тест: регистрация -> устройство -> заявка -> админ -> активация.
Запуск: python tests/smoke.py  (сервер должен работать на 127.0.0.1:8000)
"""
import http.cookiejar
import json
import os
import re
import sys
import urllib.parse
import urllib.request

BASE = os.environ.get("HMOD_URL", "http://127.0.0.1:8000")
ADMIN_EMAIL = os.environ.get("HMOD_ADMIN_EMAIL", "admin@local")
ADMIN_PASSWORD = os.environ.get("HMOD_ADMIN_PASSWORD", "ChangeMe123")


def opener():
    cj = http.cookiejar.CookieJar()
    return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))


def post(op, path, data):
    body = urllib.parse.urlencode(data).encode()
    req = urllib.request.Request(BASE + path, data=body, method="POST")
    try:
        with op.open(req) as r:
            return r.status, r.read().decode("utf-8", "replace"), r.geturl()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace"), e.geturl()


def get(op, path):
    try:
        with op.open(BASE + path) as r:
            return r.status, r.read().decode("utf-8", "replace"), r.geturl()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace"), e.geturl()


def check(cond, text):
    print(("OK   " if cond else "FAIL ") + text)
    if not cond:
        sys.exit(1)


def main():
    serial = "M6SMOKE" + os.urandom(3).hex().upper()
    email = f"smoke-{serial.lower()}@example.com"
    pwd = "smoke12345"

    user = opener()
    st, html, url = get(user, "/")
    check(st == 200 and "Прошивка" in html, "лендинг открывается")

    st, html, url = post(user, "/register", {"name": "Тест", "email": email, "password": pwd, "password2": pwd})
    check(st == 200 and "/cabinet" in url, "регистрация и вход")

    st, html, url = post(user, "/cabinet/device", {"model_id": "1", "serial": serial, "title": "Smoke ГУ"})
    check(st == 200 and serial in html, "устройство добавлено в кабинет")

    st, html, _ = post(user, "/cabinet/order", {"device_id": "1", "kind": "firmware", "note": "smoke"})
    check(st == 200 and "На проверке" in html, "заявка создана")

    admin = opener()
    st, html, url = post(admin, "/login", {"email": ADMIN_EMAIL, "password": ADMIN_PASSWORD})
    check(st == 200 and "/admin" in url or "Админка" in html, "вход администратора")
    st, html, _ = get(admin, "/admin")

    m = re.search(r"/admin/order/(\d+)/approve", html)
    check(bool(m), "в админке видна новая заявка")
    order_id = m.group(1)
    st, html, _ = post(admin, f"/admin/order/{order_id}/approve", {})
    check(st == 200 and "Код выдан" in html, "заявка подтверждена, код выдан")

    st, html, _ = get(user, "/cabinet")
    codes = re.findall(r"([A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4})", html)
    check(bool(codes), "код виден в кабинете")
    code = codes[0]
    print("     код:", code)

    req = urllib.request.Request(
        BASE + "/api/v1/activate",
        data=json.dumps({"serial": serial, "kind": "firmware", "code": code}).encode(),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req) as r:
        res = json.loads(r.read())
    check(res.get("ok") is True and "launcher" in res.get("features", []), "API активации: код принят")

    req = urllib.request.Request(
        BASE + "/api/v1/activate",
        data=json.dumps({"serial": serial, "kind": "firmware", "code": "AAAA-AAAA-AAAA-AAAA"}).encode(),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        urllib.request.urlopen(req)
        check(False, "API активации: неверный код отклонён")
    except urllib.error.HTTPError as e:
        check(e.code == 403, "API активации: неверный код отклонён (403)")

    print("\nВсе проверки пройдены.")


if __name__ == "__main__":
    main()
