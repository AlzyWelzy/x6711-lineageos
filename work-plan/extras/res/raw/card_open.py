#!/usr/bin/env python3
"""Opens the locked folder and the app backups of an X6711 SD card on a computer.

  python3 open-card-folder.py              asks for the card password, shows a list, asks what to unlock
  python3 open-card-folder.py --list       only shows the list
  python3 open-card-folder.py --all OUT    unlocks everything into the folder OUT
  python3 open-card-folder.py FOLDER ...   if the program is not on the card: FOLDER is the card or its X6711 folder

It only reads from the card, never changes it, and never replaces a file on the computer. It uses no internet.
It needs Python 3.8 or newer and the well-known package "cryptography" (https://cryptography.io).

How a locked file is built (numbers are big-endian):
  "X67BOX1" + newline   8 bytes
  slot                 80 bytes: rounds 4, salt 16, nonce 12, master key 32 + tag 16
                                 locked with AES-256-GCM; key = PBKDF2-HMAC-SHA256(password, salt, rounds); extra data = the first 8 bytes
  file salt            16 bytes: file key = HMAC-SHA256(master key, first 8 bytes + file salt)
  label size            4 bytes, then the label (name, type, date) + tag 16: nonce = chunk 0, mark 2; extra data = head without the slot
  chunks               1 MiB of data + tag 16 each: nonce = chunk number 8 bytes + mark 4 bytes (0 = more follows, 1 = last chunk)
"""
import os, sys

# Python looks for its parts in the folder of the program first. That folder is on the card, where somebody could have put a false part that steals the password.
sys.path[:] = [p for p in sys.path if p and os.path.realpath(p) != os.path.dirname(os.path.realpath(__file__))]

import argparse, getpass, hashlib, hmac, re, struct, time, unicodedata

try:
    from cryptography.exceptions import InvalidTag
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
except ImportError:
    sys.exit('The Python package "cryptography" is missing. Install it with one of these, then start again:\n'
             "  Windows:         py -m pip install cryptography\n"
             "  Mac:             python3 -m pip install cryptography\n"
             "  Debian, Ubuntu:  sudo apt install python3-cryptography\n"
             "  Fedora:          sudo dnf install python3-cryptography\n"
             "  Arch:            sudo pacman -S python-cryptography")

MAGIC, SLOT, HEAD, CHUNK, TAG, MAXLABEL = b"X67BOX1\n", 80, 108, 1 << 20, 16, 4096
PARTS = {"meta": "info.txt", "apk": "app-installer.tar", "ce": "app-data.tar", "de": "app-data-before-unlock.tar",
         "ext": "Android-data.tar", "obb": "Android-obb.tar", "media": "Android-media.tar"}


class Damaged(Exception):
    pass


def master_key(slot, password):
    """The master key inside a slot, or None when the password does not fit."""
    rounds, salt, nonce, wrapped = struct.unpack(">I16s12s48s", slot)
    if not 1000 <= rounds <= 5_000_000:
        return None
    try:
        return AESGCM(hashlib.pbkdf2_hmac("sha256", password, salt, rounds)).decrypt(nonce, wrapped, MAGIC)
    except InvalidTag:
        return None


def read_head(path):
    with open(path, "rb") as f:
        head = f.read(HEAD)
        if len(head) < HEAD or head[:8] != MAGIC:
            raise Damaged("not a locked file")
        size = struct.unpack(">I", head[104:108])[0]
        if not TAG <= size <= MAXLABEL + TAG:
            raise Damaged("damaged")
        return head, f.read(size)


class Locked:
    """One locked file whose label could be opened."""

    def __init__(self, path, master):
        self.path = path
        head, sealed = read_head(path)
        self.cipher = AESGCM(hmac.new(master, MAGIC + head[88:104], hashlib.sha256).digest())
        self.label = self.cipher.decrypt(struct.pack(">QI", 0, 2), sealed, MAGIC + head[88:108]).decode("utf-8")
        self.start = HEAD + len(sealed)
        body = os.path.getsize(path) - self.start
        self.chunks = (body + CHUNK + TAG - 1) // (CHUNK + TAG)
        self.size = body - self.chunks * TAG
        if self.chunks < 1 or self.size < 0:
            raise Damaged("damaged")

    def data(self):
        """All of the content, piece by piece. Each piece is proven genuine before it is given out."""
        with open(self.path, "rb") as f:
            f.seek(self.start)
            for i in range(self.chunks):
                last = i == self.chunks - 1
                try:
                    yield self.cipher.decrypt(struct.pack(">QI", i, last), f.read(CHUNK + TAG), None)
                except InvalidTag:
                    raise Damaged("damaged") from None


class Keys:
    """Tries the password on every slot it meets. Usually there is one; after an interrupted password change there are two."""

    def __init__(self, password):
        forms = [password] + [unicodedata.normalize(n, password) for n in ("NFC", "NFD")]  # an accent can be typed in two ways
        self.forms = [p.encode("utf-8") for p in dict.fromkeys(forms)]
        self.tried, self.masters = set(), []

    def learn(self, slot):
        if len(slot) == SLOT and slot not in self.tried:
            self.tried.add(slot)
            for p in self.forms:
                m = master_key(slot, p)
                if m and m not in self.masters:
                    self.masters.append(m)

    def open(self, path):
        """The opened file, or None when it is damaged or uses another password."""
        for again in (False, True):
            for m in self.masters:
                try:
                    return Locked(path, m)
                except InvalidTag:
                    pass
            if not again:
                self.learn(read_head(path)[0][8:8 + SLOT])
        return None


def safe(name):
    """A file name that works on Windows, Mac and Linux and cannot lead into another folder."""
    name = re.sub(r'[/\\:*?"<>|\x00-\x1f\x7f-\x9f\u200e\u200f\u202a-\u202e\u2066-\u2069]', "_", name).rstrip(". ") or "file"
    if re.match(r"(?i)(con|prn|aux|nul|com\d|lpt\d)(\.|$)", name):
        name = "_" + name
    stem, end = os.path.splitext(name)
    while len((stem + end).encode("utf-8")) > 200:
        if stem: stem = stem[:-1]
        else: end = end[:-1]
    return stem + end


def folders(path):
    return sorted(e.path for e in os.scandir(path) if e.is_dir(follow_symlinks=False)) if os.path.isdir(path) else []


def files(path):
    return sorted(e.path for e in os.scandir(path) if e.is_file(follow_symlinks=False) and e.name.endswith(".x67")) if os.path.isdir(path) else []


def find(root, keys):
    """Every locked file as (folder for the output, name, date or None, opened file), and the paths that could not be opened."""
    for n in ("locked.key", "locked.bak", "locked.new"):
        try:
            with open(os.path.join(root, "Locked", n), "rb") as f:
                if f.read(8) == MAGIC:
                    keys.learn(f.read(SLOT))
        except OSError:
            pass
    found, bad = [], []
    backups = [d for app in folders(os.path.join(root, "AppBackup")) for d in folders(app) if not d.endswith(".part")]
    for path in files(os.path.join(root, "Locked")) + [f for d in backups for f in files(d)]:
        try:
            box = keys.open(path)
        except (Damaged, OSError, ValueError):
            box = None
        if box is None:
            bad.append(path)
            continue
        app = box.label.split("|")
        if len(app) == 4 and app[0] == "app":  # app|package|date|part
            found.append((os.path.join("App backups", safe(app[1]), safe(app[2])), PARTS.get(app[3], safe(app[3]) + ".tar"), None, box))
        else:  # name, type, date in milliseconds
            f = box.label.split("\n") + ["", ""]
            found.append(("Locked folder", safe(f[0]), int(f[2]) / 1000 if f[2].isdigit() else None, box))
    return found, bad


def unlock(entry, out):
    """Writes one file. It gets its name only when every byte was proven genuine."""
    folder, name, date, box = entry
    folder = os.path.join(out, folder)
    os.makedirs(folder, exist_ok=True)
    stem, end = os.path.splitext(name)
    target, n = os.path.join(folder, name), 1
    while os.path.lexists(target):
        target, n = os.path.join(folder, f"{stem} ({n}){end}"), n + 1
    part = target + ".part"
    with open(part, "xb") as f:
        try:
            for piece in box.data():
                f.write(piece)
        except BaseException:
            f.close()
            os.remove(part)
            raise
    os.rename(part, target)
    if date is not None:
        try:
            os.utime(target, (date, date))
        except (OSError, OverflowError, ValueError):
            pass
    return target


def on_card(out, root):
    """True when the folder for the unlocked copies is on the card itself, where everybody could read them."""
    top = os.path.realpath(root)
    if os.path.basename(top).lower() == "x6711":
        top = os.path.dirname(top)
    out = os.path.realpath(out)
    try:
        return os.path.commonpath([top, out]) == top
    except ValueError:  # another drive
        return False


def human(n):
    for unit in ("bytes", "KB", "MB", "GB"):
        if n < 1024 or unit == "GB":
            return f"{n:.0f} {unit}" if unit == "bytes" else f"{n:.1f} {unit}"
        n /= 1024


def x6711(given):
    here = os.path.dirname(os.path.abspath(__file__))
    for d in ([given, os.path.join(given, "X6711"), os.path.dirname(os.path.abspath(given))] if given else [here, os.path.join(here, "X6711")]):
        if os.path.isdir(os.path.join(d, "Locked")) or os.path.isdir(os.path.join(d, "AppBackup")):
            return d
    sys.exit("No locked folder found. Start the program from the X6711 folder of the card, or give that folder: open-card-folder.py FOLDER")


def main():
    a = argparse.ArgumentParser(description="Opens the locked folder and the app backups of an X6711 SD card. It never changes the card.")
    a.add_argument("folder", nargs="?", help="the card or its X6711 folder (default: where this program is)")
    a.add_argument("--list", action="store_true", help="only show what is there")
    a.add_argument("--all", metavar="OUT", help="unlock everything into the folder OUT")
    a = a.parse_args()
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(errors="replace")
    root, ask = x6711(a.folder), sys.stdin.isatty()
    keys = Keys(getpass.getpass("Card password (nothing is shown while you type): ") if ask else sys.stdin.readline().rstrip("\r\n"))
    print("One moment")
    found, bad = find(root, keys)
    if not keys.masters:
        print("Wrong password, or there is nothing locked on this card.")
        return 3
    for i, (folder, name, date, box) in enumerate(found, 1):
        day = time.strftime("%Y-%m-%d", time.localtime(date)) if date else ""
        print(f"{i:5}  {human(box.size):>10}  {day:10}  {name if folder == 'Locked folder' else os.path.join(folder, name)}")
    print(f"{len(found)} files.")
    for p in bad:
        print("Damaged, or locked with another password:", os.path.relpath(p, root).encode("ascii", "backslashreplace").decode())
    if bad and os.path.exists(os.path.join(root, "Locked", "locked.new")):
        print("A password change was interrupted. Open the locked folder once on the phone to finish it, then try again.")
    if a.list or not found:
        return 1 if bad else 0

    chosen, out = found, a.all
    if out is None:
        if not ask:
            return 1 if bad else 0
        t = input('Unlock which files? Type their numbers, or "all", or just press Enter to stop: ').strip().lower()
        if t != "all":
            chosen = [found[int(n) - 1] for n in re.findall(r"\d+", t) if 1 <= int(n) <= len(found)]
        if not chosen:
            return 0
        d = os.path.join(os.path.expanduser("~"), "Unlocked card files")
        out = input(f"Into which folder? Press Enter for {d}: ").strip() or d
    if on_card(out, root):
        print("That folder is on the card. Unlocked copies there could be read by everybody who has the card. Choose a folder on the computer.")
        return 2
    failed = len(bad)
    for e in chosen:
        try:
            print("Unlocked:", unlock(e, out))
        except (Damaged, OSError) as x:
            failed += 1
            print("NOT unlocked:", e[1], "-", x)
    print("These copies are not locked: everybody who uses this computer can open them. Delete them when you no longer need them.")
    return 1 if failed else 0


if __name__ == "__main__":
    try:
        code = main()
    except (KeyboardInterrupt, EOFError):
        code = 130
    if os.name == "nt" and len(sys.argv) == 1 and sys.stdin.isatty():
        input("Press Enter to close this window")
    sys.exit(code)
