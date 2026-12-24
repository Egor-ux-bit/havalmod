from pathlib import Path
from urllib.parse import urlencode

from fastapi import FastAPI, Form, Request
from fastapi.responses import JSONResponse, RedirectResponse
from fastapi.staticfiles import StaticFiles
from fastapi.templating import Jinja2Templates

from . import config, db, security

APP_DIR = Path(__file__).resolve().parent

app = FastAPI(title=config.BRAND, docs_url=None, redoc_url=None)
app.mount("/static", StaticFiles(directory=APP_DIR / "static"), name="static")
templates = Jinja2Templates(directory=APP_DIR / "templates")

db.init_db()


def current_user(request: Request):
    token = request.cookies.get("sid")
    uid = security.read_session(token) if token else None
    if not uid:
        return None
    with db.connect() as conn:
        return conn.execute("SELECT * FROM users WHERE id = ?", (uid,)).fetchone()


def render(request: Request, name: str, **kw):
    ctx = {
        "brand": config.BRAND,
        "tagline": config.TAGLINE,
        "kinds": config.KINDS,
        "user": current_user(request),
        "msg": request.query_params.get("msg"),
        "err": request.query_params.get("err"),
    }
    ctx.update(kw)
    return templates.TemplateResponse(request=request, name=name, context=ctx)


def redirect(url: str, *, msg: str | None = None, err: str | None = None) -> RedirectResponse:
    params = {}
    if msg:
        params["msg"] = msg
    if err:
        params["err"] = err
    target = f"{url}?{urlencode(params)}" if params else url
    return RedirectResponse(target, status_code=303)


FEATURES = [
    ("Свой лаунчер", "Домашний экран с виджетами: медиа, погода, датчики автомобиля, мини-панель из четырёх любимых приложений."),
    ("Память", "Расширенный пользовательский раздел под приложения и данные."),
    ("Wi-Fi", "Wi-Fi в основном меню и шторке, индикатор подключения к телефону."),
    ("Обои", "Смена фона рабочего стола из настроек."),
    ("Погода и датчики", "Виджеты на домашнем экране: город, температура, АКБ, охлаждающая жидкость, масло КПП."),
    ("Кнопки руля", "Настраиваемая кнопка: рециркуляция, панель климата, температура, обдув, скорость вентилятора."),
    ("Звук", "Расширенный эквалайзер и сцены DTS для всех источников, включая Bluetooth и Android Auto."),
    ("Датчики авто", "Температура двигателя, масла коробки и другие параметры."),
    ("Приложения", "Яндекс Музыка, Яндекс Навигатор, RuStore, Android Auto, CarPlay, Онлайн ТВ и другие."),
    ("Режим «К дилеру»", "Возврат внешнего вида головного устройства к штатному из настроек."),
    ("Камера заднего вида", "Динамические линии."),
]


@app.get("/")
def index(request: Request):
    with db.connect() as conn:
        models = conn.execute("SELECT * FROM models WHERE active = 1 ORDER BY id").fetchall()
    return render(request, "index.html", models=models, features=FEATURES)


@app.get("/register")
def register_page(request: Request):
    return render(request, "register.html")


@app.post("/register")
def register(
    request: Request,
    name: str = Form(...),
    email: str = Form(...),
    password: str = Form(...),
    password2: str = Form(...),
):
    name, email = name.strip(), email.strip().lower()
    if "@" not in email or len(email) < 5:
        return redirect("/register", err="Укажите корректный e-mail")
    if len(password) < 6:
        return redirect("/register", err="Пароль должен быть не короче 6 символов")
    if password != password2:
        return redirect("/register", err="Пароли не совпадают")
    try:
        with db.connect() as conn:
            cur = conn.execute(
                "INSERT INTO users (email, name, password_hash, is_admin, created_at) VALUES (?, ?, ?, 0, ?)",
                (email, name or "Пользователь", security.hash_password(password), db.now()),
            )
            uid = cur.lastrowid
    except Exception:
        return redirect("/register", err="Этот e-mail уже зарегистрирован")
    db.log_event("register", email, uid)
    resp = redirect("/cabinet", msg="Добро пожаловать!")
    resp.set_cookie("sid", security.make_session(uid), httponly=True, samesite="lax", max_age=60 * 60 * 24 * 30)
    return resp


@app.get("/login")
def login_page(request: Request):
    return render(request, "login.html")


@app.post("/login")
def login(request: Request, email: str = Form(...), password: str = Form(...)):
    email = email.strip().lower()
    with db.connect() as conn:
        user = conn.execute("SELECT * FROM users WHERE email = ?", (email,)).fetchone()
    if not user or not security.verify_password(password, user["password_hash"]):
        return redirect("/login", err="Неверный e-mail или пароль")
    db.log_event("login", email, user["id"])
    resp = redirect("/cabinet")
    resp.set_cookie("sid", security.make_session(user["id"]), httponly=True, samesite="lax", max_age=60 * 60 * 24 * 30)
    return resp


@app.post("/logout")
def logout():
    resp = redirect("/")
    resp.delete_cookie("sid")
    return resp


@app.get("/cabinet")
def cabinet(request: Request):
    user = current_user(request)
    if not user:
        return redirect("/login", err="Войдите в личный кабинет")
    with db.connect() as conn:
        devices = conn.execute(
            """SELECT d.*, m.title AS model_title, m.slug AS model_slug
               FROM devices d JOIN models m ON m.id = d.model_id
               WHERE d.user_id = ? ORDER BY d.id DESC""",
            (user["id"],),
        ).fetchall()
        orders = conn.execute(
            """SELECT o.*, d.serial, d.title AS device_title, m.title AS model_title,
                      l.code, l.features, l.active AS license_active
               FROM orders o
               JOIN devices d ON d.id = o.device_id
               JOIN models m ON m.id = d.model_id
               LEFT JOIN licenses l ON l.device_id = o.device_id AND l.kind = o.kind
               WHERE o.user_id = ? ORDER BY o.id DESC""",
            (user["id"],),
        ).fetchall()
        models = conn.execute("SELECT * FROM models WHERE active = 1 ORDER BY id").fetchall()
    return render(request, "cabinet.html", devices=devices, orders=orders, models=models)


@app.post("/cabinet/device")
def add_device(
    request: Request,
    model_id: int = Form(...),
    serial: str = Form(...),
    title: str = Form(""),
):
    user = current_user(request)
    if not user:
        return redirect("/login")
    serial_norm = security.normalize_serial(serial)
    if len(serial_norm) < 2:
        return redirect("/cabinet", err="Укажите серийный номер головного устройства")
    with db.connect() as conn:
        exists = conn.execute("SELECT id FROM devices WHERE serial = ?", (serial_norm,)).fetchone()
        if exists:
            return redirect("/cabinet", err="Этот серийный номер уже зарегистрирован")
        conn.execute(
            "INSERT INTO devices (user_id, model_id, serial, title, created_at) VALUES (?, ?, ?, ?, ?)",
            (user["id"], model_id, serial_norm, title.strip(), db.now()),
        )
    db.log_event("device_add", serial_norm, user["id"])
    return redirect("/cabinet", msg="Устройство добавлено")


@app.post("/cabinet/order")
def create_order(
    request: Request,
    device_id: int = Form(...),
    kind: str = Form(...),
    note: str = Form(""),
):
    user = current_user(request)
    if not user:
        return redirect("/login")
    if kind not in config.KINDS:
        return redirect("/cabinet", err="Неизвестный тип услуги")
    with db.connect() as conn:
        device = conn.execute(
            "SELECT d.*, m.price_rub FROM devices d JOIN models m ON m.id = d.model_id WHERE d.id = ? AND d.user_id = ?",
            (device_id, user["id"]),
        ).fetchone()
        if not device:
            return redirect("/cabinet", err="Устройство не найдено")
        dup = conn.execute(
            "SELECT id FROM orders WHERE device_id = ? AND kind = ? AND status IN ('new', 'approved')",
            (device_id, kind),
        ).fetchone()
        if dup:
            return redirect("/cabinet", err="Заявка на эту услугу уже есть")
        amount = device["price_rub"] if kind == "firmware" else config.KINDS[kind]["price"]
        conn.execute(
            "INSERT INTO orders (user_id, device_id, kind, amount_rub, status, note, created_at) VALUES (?, ?, ?, ?, 'new', ?, ?)",
            (user["id"], device_id, kind, amount, note.strip(), db.now()),
        )
    db.log_event("order_create", f"{device['serial']} {kind}", user["id"])
    return redirect("/cabinet", msg="Заявка создана. После подтверждения оплаты здесь появится код")


def require_admin(request: Request):
    user = current_user(request)
    if not user or not user["is_admin"]:
        return None
    return user


@app.get("/admin")
def admin(request: Request):
    user = require_admin(request)
    if not user:
        return redirect("/login", err="Доступ только для администратора")
    with db.connect() as conn:
        orders = conn.execute(
            """SELECT o.*, u.email, u.name AS user_name, d.serial, d.title AS device_title,
                      m.title AS model_title, l.code
               FROM orders o
               JOIN users u ON u.id = o.user_id
               JOIN devices d ON d.id = o.device_id
               JOIN models m ON m.id = d.model_id
               LEFT JOIN licenses l ON l.device_id = o.device_id AND l.kind = o.kind
               ORDER BY (o.status = 'new') DESC, o.id DESC"""
        ).fetchall()
        stats = conn.execute(
            """SELECT (SELECT COUNT(*) FROM users) AS users,
                      (SELECT COUNT(*) FROM devices) AS devices,
                      (SELECT COUNT(*) FROM orders WHERE status = 'new') AS new_orders,
                      (SELECT COUNT(*) FROM licenses) AS licenses"""
        ).fetchone()
        models = conn.execute("SELECT * FROM models ORDER BY id").fetchall()
        events = conn.execute("SELECT * FROM events ORDER BY id DESC LIMIT 20").fetchall()
    return render(request, "admin.html", orders=orders, stats=stats, models=models, events=events)


@app.post("/admin/order/{order_id}/approve")
def approve_order(request: Request, order_id: int):
    user = require_admin(request)
    if not user:
        return redirect("/login")
    with db.connect() as conn:
        order = conn.execute(
            """SELECT o.*, d.serial FROM orders o JOIN devices d ON d.id = o.device_id WHERE o.id = ?""",
            (order_id,),
        ).fetchone()
        if not order:
            return redirect("/admin", err="Заявка не найдена")
        code = security.license_code(order["serial"], order["kind"])
        features = config.KINDS.get(order["kind"], {}).get("features", "")
        conn.execute(
            """INSERT INTO licenses (order_id, device_id, kind, code, features, active, created_at)
               VALUES (?, ?, ?, ?, ?, 1, ?)
               ON CONFLICT(device_id, kind) DO UPDATE SET
                 order_id = excluded.order_id, code = excluded.code,
                 features = excluded.features, active = 1""",
            (order["id"], order["device_id"], order["kind"], code, features, db.now()),
        )
        conn.execute(
            "UPDATE orders SET status = 'approved', processed_at = ? WHERE id = ?",
            (db.now(), order_id),
        )
    db.log_event("order_approve", f"order={order_id} code={code}", user["id"])
    return redirect("/admin", msg=f"Код выдан: {code}")


@app.post("/admin/order/{order_id}/reject")
def reject_order(request: Request, order_id: int, admin_comment: str = Form("")):
    user = require_admin(request)
    if not user:
        return redirect("/login")
    with db.connect() as conn:
        conn.execute(
            "UPDATE orders SET status = 'rejected', admin_comment = ?, processed_at = ? WHERE id = ?",
            (admin_comment.strip(), db.now(), order_id),
        )
    db.log_event("order_reject", f"order={order_id}", user["id"])
    return redirect("/admin", msg="Заявка отклонена")


@app.post("/admin/model")
def add_model(
    request: Request,
    slug: str = Form(...),
    title: str = Form(...),
    description: str = Form(""),
    price_rub: int = Form(7000),
):
    user = require_admin(request)
    if not user:
        return redirect("/login")
    slug = slug.strip().lower()
    if not slug:
        return redirect("/admin", err="Укажите slug модели")
    try:
        with db.connect() as conn:
            conn.execute(
                "INSERT INTO models (slug, title, description, price_rub) VALUES (?, ?, ?, ?)",
                (slug, title.strip(), description.strip(), price_rub),
            )
    except Exception:
        return redirect("/admin", err="Такая модель уже есть")
    return redirect("/admin", msg="Модель добавлена")


@app.get("/api/v1/health")
def api_health():
    return {"ok": True, "brand": config.BRAND}


@app.post("/api/v1/activate")
async def api_activate(request: Request):
    try:
        payload = await request.json()
    except Exception:
        return JSONResponse({"ok": False, "error": "bad_json"}, status_code=400)
    serial = security.normalize_serial(str(payload.get("serial", "")))
    kind = str(payload.get("kind", "firmware"))
    code = str(payload.get("code", "")).strip().upper()
    if not serial or not code:
        return JSONResponse({"ok": False, "error": "serial_and_code_required"}, status_code=400)

    with db.connect() as conn:
        device = conn.execute("SELECT * FROM devices WHERE serial = ?", (serial,)).fetchone()
        lic = None
        if device:
            lic = conn.execute(
                "SELECT * FROM licenses WHERE device_id = ? AND kind = ? AND active = 1",
                (device["id"], kind),
            ).fetchone()
        valid = bool(lic) and security.verify_license(serial, kind, code)
        conn.execute(
            "INSERT INTO activations (license_id, serial, kind, ok, created_at) VALUES (?, ?, ?, ?, ?)",
            (lic["id"] if lic else None, serial, kind, 1 if valid else 0, db.now()),
        )
    if not valid:
        return JSONResponse({"ok": False, "error": "invalid_or_inactive_license"}, status_code=403)
    return {"ok": True, "serial": serial, "kind": kind, "features": [f for f in lic["features"].split(",") if f]}


if __name__ == "__main__":
    import uvicorn

    uvicorn.run("app.main:app", host="0.0.0.0", port=config.PORT)
