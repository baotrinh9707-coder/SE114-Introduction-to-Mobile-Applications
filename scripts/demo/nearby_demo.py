#!/usr/bin/env python3
"""Fixed demo data for Nearby (W13-C1). Python 3.10+, standard library only.

    python scripts/demo/nearby_demo.py seed      # two accounts, verified areas, 3 listings with photos
    python scripts/demo/nearby_demo.py flow      # the W12-C two-account flow on the running demo backend
    python scripts/demo/nearby_demo.py backup    # database + photos -> demo/backup/
    python scripts/demo/nearby_demo.py restore   # demo/backup/ -> database + photos

Everything goes through the public REST API, as the Android app would, so the data is the
same as if two people had used the app. See docs/demo/demo-guide.md.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import pathlib
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

ROOT = pathlib.Path(__file__).resolve().parents[2]
PHOTOS = pathlib.Path(__file__).resolve().parent / "photos"
BACKUP = ROOT / "demo" / "backup"
COMPOSE = ["docker", "compose", "-f", str(ROOT / "compose.yaml"), "-f", str(ROOT / "compose.demo.yaml")]
API = os.environ.get("DEMO_API", "http://127.0.0.1:8080/api/v1")
MINIO = os.environ.get("DEMO_MINIO", "http://127.0.0.1:9000")
DB = ["-U", "nearby", "-d", "nearby"]

UIT = (10.8700, 106.8031)

# Demo-only test accounts. They exist only in the demo database.
ACCOUNTS = {
    "seller": {"phone": "0900000001", "password": "Demo2026a", "name": "Người bán demo", "home": UIT},
    "buyer": {"phone": "0900000002", "password": "Demo2026b", "name": "Người mua demo", "home": (10.8720, 106.8031)},
}

# A new account may post 3 listings a day: the seller keeps one for the live demo.
LISTINGS = {
    "seller": [
        ("Nồi cơm điện 1,8 L", "Nấu ngon, còn bảo hành 3 tháng", 350_000, "LIKE_NEW", "noi-com.jpg"),
        ("Ghế xoay văn phòng", "Ngồi êm, chân xoay trơn, có tựa đầu", 600_000, "USED", "ghe-xoay.jpg"),
    ],
    "buyer": [
        ("Cây monstera chậu nhỏ", "Cây khỏe, kèm chậu sứ trắng", 150_000, "USED", "cay-monstera.jpg"),
    ],
}


class DemoError(Exception):
    pass


def step(text: str) -> None:
    print(f"- {text}", flush=True)


# --- HTTP -------------------------------------------------------------------------------


def call(method: str, path: str, token: str | None = None, body: object = None, ok=(200, 201, 202, 204),
         query: dict | None = None):
    url = API + path + ("?" + urllib.parse.urlencode(query) if query else "")
    data = None if body is None else json.dumps(body).encode()
    request = urllib.request.Request(url, data=data, method=method)
    if data is not None:
        request.add_header("Content-Type", "application/json")
    if token:
        request.add_header("Authorization", "Bearer " + token)
    if method in ("POST", "PUT"):
        request.add_header("Idempotency-Key", str(uuid.uuid4()))
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            status, raw = response.status, response.read()
    except urllib.error.HTTPError as error:
        status, raw = error.code, error.read()
    except urllib.error.URLError as error:
        raise DemoError(f"Không gọi được {url}: {error.reason}. Backend demo đã bật chưa?") from error
    payload = json.loads(raw) if raw else None
    if status not in ok:
        raise DemoError(f"{method} {path} -> {status} {payload}")
    return payload


def put_photo(upload_url: str, photo: pathlib.Path) -> None:
    """PUT the bytes to the presigned URL. The URL names the address the phone uses
    (10.0.2.2 on the emulator); send it to MinIO on this machine with the signed Host."""
    signed = urllib.parse.urlsplit(upload_url)
    local = urllib.parse.urlsplit(MINIO)
    target = urllib.parse.urlunsplit((local.scheme, local.netloc, signed.path, signed.query, ""))
    request = urllib.request.Request(target, data=photo.read_bytes(), method="PUT")
    request.add_header("Host", signed.netloc)
    request.add_header("Content-Type", "image/jpeg")
    with urllib.request.urlopen(request, timeout=30):
        pass


def wait_until(what: str, check, seconds: int = 60):
    deadline = time.monotonic() + seconds
    while True:
        result = check()
        if result:
            return result
        if time.monotonic() > deadline:
            raise DemoError(f"Hết thời gian chờ: {what}")
        time.sleep(1)


def now() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


# --- Docker -----------------------------------------------------------------------------


def compose(*args: str, stdin: bytes | None = None, capture: bool = True) -> bytes:
    result = subprocess.run([*COMPOSE, *args], input=stdin, capture_output=capture)
    if result.returncode != 0:
        detail = (result.stderr or b"").decode(errors="replace").strip()
        raise DemoError(f"docker compose {' '.join(args)} thất bại: {detail}")
    return result.stdout or b""


def sql(query: str) -> str:
    return compose("exec", "-T", "postgres", "psql", *DB, "-tAc", query).decode().strip()


def wait_for_postgres() -> None:
    """A fresh volume is initialised by a temporary server first; wait for the real one."""
    def ready():
        probe = ["exec", "-T", "postgres", "pg_isready", "-h", "127.0.0.1", *DB]
        return subprocess.run([*COMPOSE, *probe], capture_output=True).returncode == 0

    wait_until("PostgreSQL sẵn sàng (chạy `docker compose ... up -d --wait` trước)", ready, seconds=120)


def wait_for_backend() -> None:
    def healthy():
        try:
            with urllib.request.urlopen(API.replace("/api/v1", "") + "/actuator/health", timeout=5) as r:
                return json.loads(r.read()).get("status") == "UP"
        except (OSError, ValueError):
            return False

    wait_until("backend /actuator/health = UP", healthy, seconds=240)


# --- Accounts ---------------------------------------------------------------------------


def login(role: str) -> str:
    account = ACCOUNTS[role]
    tokens = call("POST", "/auth/login", body={"identifier": account["phone"], "password": account["password"]})
    return tokens["accessToken"]


def otp_from_log(phone_e164: str, since: str) -> str | None:
    log = compose("logs", "--no-log-prefix", "--since", since, "backend").decode(errors="replace")
    codes = re.findall(r"SMS to " + re.escape(phone_e164) + r": (\d{6})", log)
    return codes[-1] if codes else None


def register(role: str) -> str:
    account = ACCOUNTS[role]
    phone_e164 = "+84" + account["phone"][1:]
    started = now()
    challenge = call("POST", "/auth/register/otp", body={"phone": account["phone"]})["challengeId"]
    otp = wait_until(f"mã OTP của {account['phone']} trong log backend", lambda: otp_from_log(phone_e164, started), 30)
    terms = sql("SELECT value FROM app_parameters WHERE key = 'consent.terms_version'")
    privacy = sql("SELECT value FROM app_parameters WHERE key = 'consent.privacy_version'")
    registered = call("POST", "/auth/register", body={
        "phone": account["phone"], "challengeId": challenge, "otp": otp, "password": account["password"],
        "displayName": account["name"], "termsVersion": terms, "privacyVersion": privacy, "pushMarketing": False})
    return registered["tokens"]["accessToken"]


def verify_area(token: str, home: tuple[float, float]) -> str:
    consent = call("GET", "/users/me/location-consent", token)
    if not consent.get("granted"):
        call("PUT", "/users/me/location-consent", token, {"termsVersion": consent["currentTermsVersion"]})
    verified = call("POST", "/areas/verifications", token, {
        "latitude": home[0], "longitude": home[1], "accuracyMeters": 10.0, "fixTime": now(),
        "mockLocation": False, "label": "Nhà",
        "deviceSignals": {"emulator": False, "rooted": False, "developerOptions": False, "mockLocationApp": False},
        "appVersion": "demo-seed"})
    return verified["area"]["id"]


def area_of(token: str) -> str:
    areas = call("GET", "/areas/me", token)
    return next(a["id"] for a in areas if a["active"])


def upload_photo(token: str, file_name: str) -> str:
    photo = PHOTOS / file_name
    upload = call("POST", "/listings/images/upload-url", token,
                  {"contentType": "image/jpeg", "sizeBytes": photo.stat().st_size})
    put_photo(upload["uploadUrl"], photo)
    image_id = upload["imageId"]
    call("POST", f"/listings/images/{image_id}/complete", token, {})
    image = wait_until(f"ảnh {file_name} được xử lý", lambda: (
        lambda i: i if i["status"] != "UPLOADING" else None)(call("GET", f"/listings/images/{image_id}", token)))
    if image["status"] != "READY":
        raise DemoError(f"Ảnh {file_name} bị từ chối: {image.get('rejectReason')}")
    return image_id


def post_listing(token: str, area_id: str, at: tuple[float, float], title: str, description: str, price: int,
                 condition: str, photo: str) -> str:
    listing = call("POST", "/listings", token, {
        "areaId": area_id, "title": title, "description": description, "condition": condition, "priceVnd": price,
        "categoryId": 1, "latitude": at[0], "longitude": at[1], "imageIds": [upload_photo(token, photo)]})
    if listing["status"] != "ACTIVE":
        raise DemoError(f"Tin {title} có trạng thái {listing['status']}")
    return listing["id"]


# --- Commands ---------------------------------------------------------------------------


def seed(_args) -> None:
    wait_for_backend()
    for role, account in ACCOUNTS.items():
        try:
            login(role)
            raise DemoError(f"Tài khoản {account['phone']} đã có. Dữ liệu demo đã được nạp; dùng `restore` để làm lại.")
        except DemoError as error:
            if "INVALID_CREDENTIALS" not in str(error):
                raise
    for role, account in ACCOUNTS.items():
        token = register(role)
        step(f"Đăng ký {account['name']} ({account['phone']})")
        area_id = verify_area(token, account["home"])
        step(f"Xác minh khu vực của {account['name']} tại {account['home']}")
        for title, description, price, condition, photo in LISTINGS[role]:
            post_listing(token, area_id, account["home"], title, description, price, condition, photo)
            step(f"Đăng tin '{title}' ({f'{price:,}'.replace(',', '.')} đ)")
    print("Xong: hai tài khoản, hai khu vực đã xác minh, 3 tin có ảnh.")


def flow(_args) -> None:
    """The W12-C demo script (DemoFlowEndToEndTests) against the running demo backend."""
    wait_for_backend()
    seller, buyer = login("seller"), login("buyer")
    pin, buyer_home = ACCOUNTS["seller"]["home"], ACCOUNTS["buyer"]["home"]
    before = {role: call("GET", "/users/me/reputation", token) for role, token in
              (("seller", seller), ("buyer", buyer))}

    listing = post_listing(seller, area_of(seller), pin, "Xe đạp mini Nhật", "Đi êm, mới thay lốp", 900_000, "USED",
                           "xe-dap.jpg")
    step("1. Người bán đăng tin 'Xe đạp mini Nhật': ACTIVE")

    feed = call("GET", "/feed", buyer, query={"lat": buyer_home[0], "lon": buyer_home[1]})
    if listing not in [item["id"] for item in feed["items"]]:
        raise DemoError("Tin mới không có trong tin gần của người mua")
    if "pin" in call("GET", f"/listings/{listing}", buyer):
        raise DemoError("Người mua thấy ghim riêng của người bán")
    step("2. Người mua thấy tin trong tin gần, không thấy ghim riêng")

    trade = call("POST", "/transactions", buyer, {"listingId": listing, "price": 850_000})["summary"]["id"]
    accepted = call("POST", f"/transactions/{trade}/accept", seller, {"version": 0})
    if accepted["summary"]["status"] != "ACCEPTED":
        raise DemoError(f"Giao dịch không ACCEPTED: {accepted['summary']['status']}")
    if call("GET", f"/listings/{listing}", seller)["status"] != "RESERVED":
        raise DemoError("Tin không chuyển RESERVED")
    step("3-4. Đề nghị 850.000 đ, người bán chấp nhận: ACCEPTED, tin RESERVED")

    meet_at = (dt.datetime.now(dt.timezone.utc) + dt.timedelta(minutes=10)).isoformat(timespec="seconds")
    point = {"latitude": pin[0], "longitude": pin[1]}
    appointment = call("POST", f"/transactions/{trade}/appointments", buyer,
                       {"meetAt": meet_at.replace("+00:00", "Z"), "placeName": "Cổng trường", "point": point})["id"]
    call("POST", f"/appointments/{appointment}/confirm", seller, {})
    step("5. Hẹn ở cổng trường sau 10 phút, người bán xác nhận")

    for token in (buyer, seller):
        nonce = call("POST", f"/appointments/{appointment}/check-ins/nonce", token, {})["nonce"]
        call("POST", f"/appointments/{appointment}/check-ins", token,
             {"nonce": nonce, "point": point, "accuracyMeters": 10.0, "fixTime": now()})
    status = call("GET", f"/appointments/{appointment}/check-ins/status", buyer)["status"]
    if status != "BOTH_NEAR_MEETING":
        raise DemoError(f"Check-in: {status}")
    step("6. Cả hai check-in: BOTH_NEAR_MEETING")

    version = call("GET", f"/transactions/{trade}", buyer)["version"]
    call("POST", f"/transactions/{trade}/confirm-handover", seller, {"version": version})
    done = call("POST", f"/transactions/{trade}/confirm-receipt", buyer, {"version": version + 1})
    if done["summary"]["status"] != "COMPLETED" or call("GET", f"/listings/{listing}", seller)["status"] != "SOLD":
        raise DemoError("Giao dịch không COMPLETED hoặc tin không SOLD")
    step("7. Giao và nhận hàng: COMPLETED, tin SOLD")

    for token, tags in ((buyer, ["FRIENDLY"]), (seller, [])):
        call("POST", f"/transactions/{trade}/reviews", token, {
            "stars": 5, "tagCodes": tags, "wouldTradeAgain": True, "comment": "Giao dịch nhanh, đúng hẹn"})
    step("8. Hai bên đánh giá 5 sao")

    for role, token in (("seller", seller), ("buyer", buyer)):
        old = before[role]
        panel = wait_until(f"uy tín của {role} được cập nhật", lambda: (
            lambda p: p if p["completedCount"] > old["completedCount"] and p["reviewCount"] > old["reviewCount"]
            else None)(call("GET", "/users/me/reputation", token)), 30)
        step(f"9. Uy tín {ACCOUNTS[role]['name']}: {panel['completedCount']} giao dịch, "
             f"{panel['reviewCount']} đánh giá")
    print("Luồng demo chạy trọn vẹn trên backend demo.")


def backup(args) -> None:
    target = pathlib.Path(args.dir)
    target.mkdir(parents=True, exist_ok=True)
    dump = compose("exec", "-T", "postgres", "pg_dump", *DB, "-Fc", "--no-owner")
    (target / "nearby.dump").write_bytes(dump)
    step(f"Cơ sở dữ liệu -> {target / 'nearby.dump'} ({len(dump) // 1024} KB)")
    minio = compose("ps", "-q", "minio").decode().strip()
    photos = subprocess.run(["docker", "run", "--rm", "--volumes-from", minio, "alpine:3.22",
                             "tar", "-C", "/data", "-cf", "-", "."], capture_output=True, check=True).stdout
    (target / "minio.tar").write_bytes(photos)
    step(f"Ảnh (MinIO) -> {target / 'minio.tar'} ({len(photos) // 1024} KB)")
    commit = subprocess.run(["git", "-C", str(ROOT), "rev-parse", "--short", "HEAD"], capture_output=True,
                            text=True).stdout.strip()
    manifest = {"createdAt": now(), "backendCommit": commit,
                "flywayVersion": sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1"),
                "users": int(sql("SELECT count(*) FROM users WHERE status = 'ACTIVE'")),
                "listings": int(sql("SELECT count(*) FROM listings")),
                "accounts": {role: {"phone": a["phone"], "name": a["name"]} for role, a in ACCOUNTS.items()}}
    (target / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", "utf-8")
    print(f"Đã sao lưu: {manifest}")


def restore(args) -> None:
    source = pathlib.Path(args.dir)
    dump, photos = (source / "nearby.dump").read_bytes(), (source / "minio.tar").read_bytes()
    wait_for_postgres()
    compose("stop", "backend")
    step("Dừng backend")
    compose("exec", "-T", "postgres", "dropdb", "-U", "nearby", "--if-exists", "--force", "nearby")
    compose("exec", "-T", "postgres", "createdb", "-U", "nearby", "nearby")
    compose("exec", "-T", "postgres", "pg_restore", *DB, "--no-owner", "--exit-on-error", stdin=dump)
    step(f"Khôi phục cơ sở dữ liệu từ {source / 'nearby.dump'}")
    compose("stop", "minio")
    minio = compose("ps", "-aq", "minio").decode().strip()
    subprocess.run(["docker", "run", "--rm", "-i", "--volumes-from", minio, "alpine:3.22", "sh", "-c",
                    "find /data -mindepth 1 -delete && tar -C /data -xf -"], input=photos, check=True)
    compose("start", "minio")
    step(f"Khôi phục ảnh từ {source / 'minio.tar'}")
    # Nonces, rate limits and idempotency keys of the old data, and queued events, are dropped.
    compose("exec", "-T", "redis", "redis-cli", "FLUSHALL")
    compose("up", "-d", "--force-recreate", "--wait", "rabbitmq")
    step("Xóa bộ nhớ đệm Redis và hàng đợi RabbitMQ")
    compose("start", "backend")
    wait_for_backend()
    login("seller")
    login("buyer")
    print("Đã khôi phục. Hai tài khoản demo đăng nhập được.")


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("seed", help="tạo hai tài khoản và tin mẫu").set_defaults(run=seed)
    commands.add_parser("flow", help="chạy luồng demo hai tài khoản").set_defaults(run=flow)
    for name, run in (("backup", backup), ("restore", restore)):
        command = commands.add_parser(name, help=f"{name} cơ sở dữ liệu và ảnh")
        command.add_argument("--dir", default=str(BACKUP))
        command.set_defaults(run=run)
    args = parser.parse_args()
    try:
        args.run(args)
    except DemoError as error:
        print(f"LỖI: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
