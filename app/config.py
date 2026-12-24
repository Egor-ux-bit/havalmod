import os
import secrets
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent
if os.name == "nt":
    _DEFAULT_DATA = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "havalmod"
else:
    _DEFAULT_DATA = BASE_DIR / "data"
DATA_DIR = Path(os.environ.get("HMOD_DATA") or _DEFAULT_DATA)
DATA_DIR.mkdir(parents=True, exist_ok=True)
DB_PATH = Path(os.environ.get("HMOD_DB", DATA_DIR / "havalmod.db"))
PORT = int(os.environ.get("PORT", "8008"))

BRAND = os.environ.get("HMOD_BRAND", "M6 Mod")
TAGLINE = "Прошивка и моды для головных устройств Haval"

KINDS = {
    "firmware": {"title": "Прошивка M6 Mod", "price": 7000, "features": "launcher,widgets,weather,sensors,eq,dts,wallpapers,steering,dealer,camera,wifi,apps,memory"},
    "memory": {"title": "Расширение раздела памяти", "price": 1500, "features": "memory"},
    "apps": {"title": "Набор приложений", "price": 2500, "features": "apps"},
}

ADMIN_EMAIL = os.environ.get("HMOD_ADMIN_EMAIL", "admin@local")
ADMIN_PASSWORD = os.environ.get("HMOD_ADMIN_PASSWORD", "ChangeMe123")


def _load_secret() -> str:
    path = DATA_DIR / "secret.key"
    if path.exists():
        return path.read_text(encoding="utf-8").strip()
    value = secrets.token_hex(32)
    path.write_text(value, encoding="utf-8")
    return value


SECRET = _load_secret()
