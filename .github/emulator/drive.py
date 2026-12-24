"""Drives the debug APK with adb: pseudo, playback, background, swipe to queue, queue, network cut. Screenshots in shots/."""
import glob
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "app.zsound.android.debug"
os.makedirs("shots", exist_ok=True)
results = []


def sh(cmd, timeout=60):
    return subprocess.run(["adb", "shell", cmd], capture_output=True, text=True, timeout=timeout).stdout


def shot(name):
    with open(f"shots/{name}.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)


def nodes():
    """(text or description, bounds) of everything on screen."""
    for _ in range(4):
        said = sh("uiautomator dump /sdcard/ui.xml 2>&1")
        raw = sh("cat /sdcard/ui.xml")
        if "dumped to" in said and raw.startswith("<?xml"):
            out = []
            for n in ET.fromstring(raw).iter("node"):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
                out.append((n.get("text") or n.get("content-desc") or "", (x1, y1, x2, y2)))
            return out
        time.sleep(1)
    return []


def find(label, wait=12, exact=True, last=False):
    end = time.time() + wait
    while True:
        hits = [b for t, b in nodes() if (t == label if exact else label in t)]
        if hits:
            return hits[-1 if last else 0]
        if time.time() > end:
            return None
        time.sleep(0.7)


def tap(box):
    sh(f"input tap {(box[0] + box[2]) // 2} {(box[1] + box[3]) // 2}")
    time.sleep(1)


def tap_text(label, **kw):
    box = find(label, **kw)
    if box:
        tap(box)
    else:
        print("introuvable :", label, flush=True)
    return box is not None


def check(name, ok, detail=""):
    results.append((name, bool(ok)))
    print(("OK   " if ok else "FAIL ") + name, detail, flush=True)


def session():
    """(state, position in s, title) of the app's media session."""
    dump = sh("dumpsys media_session")
    part = dump[dump.find(PKG):]
    state = re.search(r"state=PlaybackState \{state=(\w+)\(?\d*\)?, position=(\d+)", part)
    title = re.search(r"description=(.*)", part)
    return (state.group(1) if state else "?", int(state.group(2)) / 1000 if state else -1, title.group(1).strip() if title else "")


def wait_playing(limit=30):
    end = time.time() + limit
    while time.time() < end:
        s = session()
        if s[0] == "PLAYING" and s[2]:
            return s
        time.sleep(1)
    return session()


def launch():
    sh(f"am start -W -n {PKG}/app.zsound.android.MainActivity")
    time.sleep(5)


def pseudo():
    tap_text("Profil")
    shot("02-menu-sans-pseudo")
    tap_text("Choisir un pseudo")
    tap_text("Pseudo", wait=6)
    sh("input text Alex")
    time.sleep(1)
    shot("03-saisie-pseudo")
    tap_text("Enregistrer")
    shot("04-menu-pseudo")
    check("pseudo dans le menu", find("Alex", wait=5))
    sh("input keyevent 4")
    check("pseudo dans l'accueil", find(", Alex", wait=6, exact=False))
    sh(f"am force-stop {PKG}")
    launch()
    check("pseudo gardé après redémarrage", find(", Alex", exact=False))


def search():
    tap_text("Recherche", last=True)
    time.sleep(3)
    shot("05-recherche")
    tap_text("Titres, artistes, albums...", wait=8)
    sh("input text ninho%sdes%spiges")
    time.sleep(1)
    sh("input keyevent 66")
    find("Options", wait=20)
    shot("06-resultats")
    rows = [b for t, b in nodes() if t == "Options"]
    check("résultats de recherche", len(rows) >= 3, f"{len(rows)} titres")
    return rows


def queue():
    mini = find("Pause", wait=5)
    if not mini:
        return check("lecteur réduit visible", False)
    sh(f"input tap 300 {(mini[1] + mini[3]) // 2}")
    time.sleep(3)
    shot("08-lecteur")
    tap_text("File d'attente", last=True)
    time.sleep(2)
    shot("09-file")
    handles = [b for t, b in nodes() if t == "Déplacer"]
    check("titres dans la file", len(handles) >= 2, len(handles))
    if len(handles) < 2:
        return

    def names():
        skip = ("Déplacer", "Retirer", "")
        return [t for t, b in nodes() if t not in skip and handles[0][1] - 40 <= b[1] <= handles[1][3]]

    first = names()
    x, y = (handles[0][0] + handles[0][2]) // 2, (handles[0][1] + handles[0][3]) // 2
    sh(f"input draganddrop {x} {y} {x} {y + handles[1][1] - handles[0][1] + 20} 900")
    time.sleep(1.5)
    shot("10-file-reordonnee")
    moved = names()
    check("glisser-déposer change l'ordre", moved != first, f"{first} -> {moved}")
    sh(f"input swipe 700 {y} 60 {y} 250")
    time.sleep(1.5)
    shot("11-titre-retire")
    left = names()
    check("balayage gauche retire le titre", left != moved, f"{moved} -> {left}")
    tap_text("Tout effacer")
    time.sleep(1)
    shot("12-tout-effacer")
    check("tout effacer", find("Rien à suivre.", wait=4) or not find("Déplacer", wait=1))


def network():
    launch()
    if session()[0] != "PLAYING":
        tap_text("Lecture", wait=4)
    sh("input keyevent 3")
    a = session()
    time.sleep(15)
    b = session()
    check("lecture en arrière-plan", b[0] == "PLAYING", f"{a} -> {b}")
    sh("cmd connectivity airplane-mode enable")
    time.sleep(12)
    cut = session()
    sh("cmd connectivity airplane-mode disable")
    time.sleep(15)
    back = session()
    check("coupure réseau de 12 s : même titre, lecture active", cut[2] == back[2] and back[0] == "PLAYING", f"{cut} -> {back}")


def screens():
    launch()
    tap_text("Accueil", last=True)
    time.sleep(3)
    shot("13-accueil")
    for label, name in (("Titres likés", "14-likes"), ("Récents", "15-recents")):
        if tap_text(label):
            time.sleep(1.5)
            shot(name)
            sh("input keyevent 4")
            time.sleep(1)
    tap_text("Artistes")
    time.sleep(1.5)
    shot("16-artistes-suivis")
    check("raccourci Artistes ouvre la bibliothèque", find("Nouvelle playlist", wait=4))
    tap_text("Accueil", last=True)
    tap_text("Profil")
    tap_text("Préférences et confidentialité")
    time.sleep(1)
    shot("17-reglages")
    tap_text("Zsound Bleu", exact=False)
    time.sleep(1)
    tap_text("Accueil", last=True)
    time.sleep(2)
    shot("18-accueil-bleu")
    tap_text("Bibliothèque", last=True)
    time.sleep(1)
    shot("19-bibliotheque-bleu")


def main():
    apk = glob.glob("app/build/outputs/apk/debug/*.apk")[0]
    subprocess.run(["adb", "install", "-r", apk], check=True)
    sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
    sh("logcat -c")
    launch()
    shot("01-accueil-premier-lancement")
    pseudo()
    rows = search()
    if len(rows) >= 3:
        sh(f"input tap 400 {(rows[0][1] + rows[0][3]) // 2}")
        started = wait_playing()
        time.sleep(6)
        check("lecture lancée", session()[0] == "PLAYING", f"{started} -> {session()}")
        before = session()[2]
        for i, row in enumerate(rows[1:4]):
            y = (row[1] + row[3]) // 2
            if y > 1900:
                break
            sh(f"input swipe 250 {y} 800 {y} 350")
            time.sleep(0.4)
            if i == 0:
                shot("07-ajout-file")
            time.sleep(1)
        check("glisser ne lance pas le titre", session()[2] == before, session())
        queue()
        network()
        for i in range(4):
            old = session()[2]
            sh("input keyevent 87")  # media next
            time.sleep(4)
            s = wait_playing(20)
            check(f"titre suivant {i + 1}", s[0] == "PLAYING" and s[2] != old, s)
    screens()


try:
    main()
except Exception as e:  # keep the screenshots and the log whatever happens
    shot("99-erreur")
    check("scénario complet", False, repr(e))
log = subprocess.run(["adb", "logcat", "-d"], capture_output=True, text=True, errors="replace").stdout
keep = [line for line in log.splitlines() if re.search(r"ZsTTFA|ZsPlayer|ZsExtractor|FATAL|AndroidRuntime", line)]
with open("shots/log.txt", "w") as f:
    f.write("\n".join(keep))
print("\n".join(keep[-60:]))
check("aucun plantage", not any("FATAL EXCEPTION" in line for line in keep))
failed = [name for name, ok in results if not ok]
print(f"{len(results) - len(failed)}/{len(results)} vérifications passées ; échecs : {failed}")
sys.exit(1 if failed else 0)
