import hashlib
import hmac
import os
import time

from . import config

_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
_ITERATIONS = 240_000


def _derive(purpose: str) -> bytes:
    return hmac.new(config.SECRET.encode(), purpose.encode(), hashlib.sha256).digest()


def hash_password(password: str) -> str:
    salt = os.urandom(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, _ITERATIONS)
    return f"pbkdf2${_ITERATIONS}${salt.hex()}${digest.hex()}"


def verify_password(password: str, stored: str) -> bool:
    try:
        _, iterations, salt_hex, digest_hex = stored.split("$")
        digest = hashlib.pbkdf2_hmac("sha256", password.encode(), bytes.fromhex(salt_hex), int(iterations))
        return hmac.compare_digest(digest.hex(), digest_hex)
    except Exception:
        return False


def normalize_serial(serial: str) -> str:
    return "".join(ch for ch in serial.upper() if ch.isalnum())


def make_session(user_id: int) -> str:
    ts = str(int(time.time()))
    payload = f"{user_id}:{ts}"
    sig = hmac.new(_derive("session"), payload.encode(), hashlib.sha256).hexdigest()[:32]
    return f"{payload}:{sig}"


def read_session(token: str) -> int | None:
    try:
        user_id, ts, sig = token.split(":")
        payload = f"{user_id}:{ts}"
        expected = hmac.new(_derive("session"), payload.encode(), hashlib.sha256).hexdigest()[:32]
        if not hmac.compare_digest(sig, expected):
            return None
        if time.time() - int(ts) > 60 * 60 * 24 * 30:
            return None
        return int(user_id)
    except Exception:
        return None


def license_code(serial: str, kind: str) -> str:
    key = hmac.new(_derive("license"), f"{normalize_serial(serial)}|{kind}".encode(), hashlib.sha256).digest()
    chars = [_ALPHABET[b % len(_ALPHABET)] for b in key[:15]]
    checksum = _ALPHABET[sum(key[:15]) % len(_ALPHABET)]
    code = "".join(chars) + checksum
    return "-".join(code[i:i + 4] for i in range(0, 16, 4))


def verify_license(serial: str, kind: str, code: str) -> bool:
    expected = license_code(serial, kind)
    return hmac.compare_digest(code.strip().upper(), expected)
