"""Тест JSON API для Static Site: модели, регистрация, кабинет, админка, активация.
Запуск: python tests/api_smoke.py  (сервер на 127.0.0.1:8008)
"""
import json
import os
import sys
import urllib.error
import urllib.request

BASE = os.environ.get("HMOD_URL", "http://127.0.0.1:8008")
ADMIN_EMAIL = os.environ.get("HMOD_ADMIN_EMAIL", "admin@local")
ADMIN_PASSWORD = os.environ.get("HMOD_ADMIN_PASSWORD", "ChangeMe123")


def call(method, path, body=None, token=None, extra_headers=None):
    data = json.dumps(body).encode() if body is not None else None
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if extra_headers:
        headers.update(extra_headers)
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req) as r:
            return r.status, json.loads(r.read() or b"{}"), dict(r.headers)
    except urllib.error.HTTPError as e:
        try:
            payload = json.loads(e.read() or b"{}")
        except Exception:
            payload = {}
        return e.code, payload, dict(e.headers)


def check(cond, text):
    print(("OK   " if cond else "FAIL ") + text)
    if not cond:
        sys.exit(1)


def main():
    serial = "M6API" + os.urandom(3).hex().upper()
    email = f"api-{serial.lower()}@example.com"

    st, data, _ = call("GET", "/api/v1/models")
    check(st == 200 and len(data.get("models", [])) >= 1, "GET /api/v1/models")

    st, data, hdrs = call("GET", "/api/v1/models", extra_headers={"Origin": "https://example.onrender.com"})
    check(hdrs.get("access-control-allow-origin") in ("*", "https://example.onrender.com"), "CORS-заголовок для статики")

    st, data, _ = call("POST", "/api/v1/auth/register", {"name": "API", "email": email, "password": "api12345"})
    check(st == 200 and data.get("token"), "POST /api/v1/auth/register")
    user_token = data["token"]

    st, data, _ = call("GET", "/api/v1/cabinet", token=user_token)
    check(st == 200, "GET /api/v1/cabinet")
    model_id = 1

    st, data, _ = call("POST", "/api/v1/cabinet/device", {"model_id": model_id, "serial": serial, "title": "API ГУ"}, token=user_token)
    check(st == 200 and data.get("ok"), "POST /api/v1/cabinet/device")

    st, data, _ = call("GET", "/api/v1/cabinet", token=user_token)
    device_id = data["devices"][0]["id"]
    check(len(data["devices"]) == 1, "устройство видно в кабинете")

    st, data, _ = call("POST", "/api/v1/cabinet/order", {"device_id": device_id, "kind": "firmware", "note": "api"}, token=user_token)
    check(st == 200 and data.get("ok"), "POST /api/v1/cabinet/order")

    st, data, _ = call("POST", "/api/v1/admin/login", {"email": ADMIN_EMAIL, "password": ADMIN_PASSWORD})
    check(st == 200 and data.get("token"), "POST /api/v1/admin/login")
    admin_token = data["token"]

    st, data, _ = call("GET", "/api/v1/admin/overview", token=admin_token)
    check(st == 200 and data.get("orders"), "GET /api/v1/admin/overview")
    order = next((o for o in data["orders"] if o["serial"] == serial and o["status"] == "new"), None)
    check(order is not None, "новая заявка видна в админке")
    order_id = order["id"]

    st, data, _ = call("POST", f"/api/v1/admin/orders/{order_id}/approve", token=admin_token)
    check(st == 200 and data.get("code"), "POST approve по API")
    code = data["code"]

    st, data, _ = call("GET", "/api/v1/cabinet", token=user_token)
    order = next((o for o in data["orders"] if o["id"] == order_id), None)
    check(bool(order and order.get("code") == code), "код виден в кабинете")

    st, data, _ = call("POST", "/api/v1/activate", {"serial": serial, "kind": "firmware", "code": code})
    check(st == 200 and data.get("ok"), "POST /api/v1/activate")

    st, data, _ = call("GET", "/api/v1/admin/overview", token=user_token)
    check(st == 403, "не-админ не попадает в админку (403)")

    print("\nAPI: все проверки пройдены.")


if __name__ == "__main__":
    main()
