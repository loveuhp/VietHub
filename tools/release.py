#!/usr/bin/env python3
"""Phát hành một bản cập nhật VietHub: tự nâng phiên bản, thêm changelog, đóng gói zip.

Cách dùng (chạy ở thư mục gốc dự án hoặc bất cứ đâu):
    1. Ghi các thay đổi của bản mới vào changes/NEXT.md (mỗi dòng một ý, bắt đầu bằng "- ").
    2. python3 tools/release.py

Script sẽ:
    - nâng VERSION (1.64 -> 1.65) và BUILD (+1) trong version.properties
      (app/build.gradle đọc file này nên versionName / versionCode tự đổi theo);
    - thêm mục "## Mới trong 1.65" vào README.md (đúng định dạng CI dùng làm ghi chú bản phát hành)
      và sửa số phiên bản ở dòng tiêu đề README;
    - ghi app/src/main/assets/changelog.txt (toàn bộ lịch sử thay đổi, đóng gói trong APK để app luôn hiện changelog của bản đang cài);
    - ghi changes/LATEST.md (chỉ mục của bản vừa phát hành, tiện dán vào GitHub Release);
    - làm trống changes/NEXT.md;
    - đóng gói ../VietHub-v1_65.zip (bỏ build, .gradle, .idea, local.properties).

Tuỳ chọn:
    --dry-run      chỉ in ra việc sẽ làm, không ghi gì
    --no-zip       không đóng gói zip
    --pack-only    chỉ đóng gói lại zip của phiên bản hiện tại (không nâng phiên bản, không đụng README)
    --out THƯMỤC   nơi đặt file zip (mặc định: thư mục cha của dự án)
    --set 1.70     đặt thẳng phiên bản mới (build vẫn +1 nếu không dùng --build)
    --build N      đặt thẳng số build mới (phải lớn hơn build hiện tại)
"""
import argparse
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
VERSION_FILE = ROOT / "version.properties"
README = ROOT / "README.md"
NEXT = ROOT / "changes" / "NEXT.md"
LATEST = ROOT / "changes" / "LATEST.md"
# Lịch sử thay đổi đóng gói TRONG APK: màn Cài đặt > Cập nhật luôn hiện changelog của bản đang cài (kể cả offline).
CHANGELOG_ASSET = ROOT / "app" / "src" / "main" / "assets" / "changelog.txt"

NEXT_TEMPLATE = (
    '<!-- Ghi các thay đổi của BẢN SẮP PHÁT HÀNH vào đây, mỗi dòng một ý, bắt đầu bằng "- ". -->\n'
    '<!-- Khi chạy `python3 tools/release.py`, các dòng này tự thành mục "## Mới trong X.YY" trong README.md -->\n'
    "<!-- và ghi chú bản phát hành trên GitHub; sau đó file này được làm trống. Dòng bắt đầu bằng \"<!--\" bị bỏ qua. -->\n"
)

SKIP_DIRS = {"build", ".gradle", ".idea", "__pycache__", ".git", ".cxx"}
SKIP_FILES = {"local.properties", ".DS_Store"}


def die(msg):
    print("LỖI: " + msg, file=sys.stderr)
    sys.exit(1)


def read_props():
    props = {}
    for line in VERSION_FILE.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        props[k.strip()] = v.strip()
    if "VERSION" not in props or "BUILD" not in props:
        die("version.properties thiếu VERSION hoặc BUILD")
    return props


def write_props(version, build):
    out = []
    for line in VERSION_FILE.read_text(encoding="utf-8").splitlines():
        if line.startswith("VERSION="):
            line = "VERSION=" + version
        elif line.startswith("BUILD="):
            line = "BUILD=" + str(build)
        out.append(line)
    VERSION_FILE.write_text("\n".join(out) + "\n", encoding="utf-8")


def read_notes():
    if not NEXT.exists():
        die("Chưa có changes/NEXT.md. Hãy tạo và ghi thay đổi, mỗi dòng bắt đầu bằng \"- \".")
    notes = []
    for line in NEXT.read_text(encoding="utf-8").splitlines():
        t = line.strip()
        if not t or t.startswith("<!--"):
            continue
        if not t.startswith("- "):
            die('Dòng trong changes/NEXT.md phải bắt đầu bằng "- ": ' + t[:60])
        notes.append(t)
    if not notes:
        die("changes/NEXT.md đang trống: hãy ghi các chức năng mới / thay đổi trước khi phát hành.")
    return notes


def next_version(cur, forced):
    m = re.fullmatch(r"(\d+)\.(\d+)", cur)
    if not m:
        die("VERSION phải có dạng 1.64, hiện là: " + cur)
    if forced:
        if not re.fullmatch(r"\d+\.\d+", forced):
            die("--set phải có dạng 1.70")
        return forced
    return "%s.%d" % (m.group(1), int(m.group(2)) + 1)


def update_readme(text, version, notes):
    header = "## Mới trong " + version
    if any(l.strip() == header for l in text.splitlines()):
        die("README.md đã có mục '%s' rồi (đã phát hành bản này?)." % header)
    # tiêu đề: "# VietHub by HuyArs 1.64 – ..."
    text, n = re.subn(r"^(# VietHub by HuyArs )\d+\.\d+", r"\g<1>" + version, text, count=1, flags=re.M)
    if n == 0:
        print("Cảnh báo: không thấy dòng tiêu đề '# VietHub by HuyArs X.YY' trong README.md", file=sys.stderr)
    section = header + "\n" + "\n".join(notes) + "\n\n"
    m = re.search(r"^## Mới trong ", text, flags=re.M)
    if m:
        return text[:m.start()] + section + text[m.start():]
    return text.rstrip("\n") + "\n\n" + section.rstrip("\n") + "\n"


def write_changelog_asset(readme_text):
    """Chép mọi mục "## Mới trong X.YY" của README.md vào assets/changelog.txt (bản mới nhất ở trên cùng)."""
    secs = re.findall(r"^## Mới trong .*?(?=^## Mới trong |\Z)", readme_text, flags=re.M | re.S)
    CHANGELOG_ASSET.parent.mkdir(parents=True, exist_ok=True)
    CHANGELOG_ASSET.write_text("\n".join(x.rstrip("\n") + "\n" for x in secs), encoding="utf-8")
    return len(secs)


def make_zip(path, version_tag):
    root_name = ROOT.name
    count = 0
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        for f in sorted(ROOT.rglob("*")):
            rel = f.relative_to(ROOT)
            if any(part in SKIP_DIRS for part in rel.parts):
                continue
            if f.is_dir() or f.name in SKIP_FILES or f.suffix == ".zip":
                continue
            z.write(f, str(Path(root_name) / rel))
            count += 1
    return count


def main():
    ap = argparse.ArgumentParser(description="Nâng phiên bản + changelog + đóng gói zip VietHub")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--no-zip", action="store_true")
    ap.add_argument("--pack-only", action="store_true")
    ap.add_argument("--out")
    ap.add_argument("--set", dest="set_version")
    ap.add_argument("--build", type=int)
    a = ap.parse_args()

    props = read_props()
    cur_ver, cur_build = props["VERSION"], int(props["BUILD"])
    if a.pack_only:
        out_dir = Path(a.out).resolve() if a.out else ROOT.parent
        out_dir.mkdir(parents=True, exist_ok=True)
        zip_name = "VietHub-v%s.zip" % cur_ver.replace(".", "_")
        zp = out_dir / zip_name
        write_changelog_asset(README.read_text(encoding="utf-8"))
        if zp.exists():
            zp.unlink()
        print("Đã đóng gói lại %d file vào %s (phiên bản %s, build %d)" % (make_zip(zp, cur_ver), zp, cur_ver, cur_build))
        return
    notes = read_notes()
    new_ver = next_version(cur_ver, a.set_version)
    new_build = a.build if a.build is not None else cur_build + 1
    if new_build <= cur_build:
        die("BUILD mới (%d) phải lớn hơn BUILD hiện tại (%d), nếu không Android coi là hạ cấp và từ chối cài đè." % (new_build, cur_build))

    zip_name = "VietHub-v%s.zip" % new_ver.replace(".", "_")
    out_dir = Path(a.out).resolve() if a.out else ROOT.parent
    print("Phiên bản: %s (build %d)  ->  %s (build %d)" % (cur_ver, cur_build, new_ver, new_build))
    print("Changelog (%d dòng):" % len(notes))
    for n in notes:
        print("  " + n)
    print("Zip: " + str(out_dir / zip_name))
    if a.dry_run:
        print("(--dry-run: chưa ghi gì)")
        return

    readme_text = README.read_text(encoding="utf-8")
    new_readme = update_readme(readme_text, new_ver, notes)

    write_props(new_ver, new_build)
    README.write_text(new_readme, encoding="utf-8")
    LATEST.write_text("## Mới trong %s\n%s\n" % (new_ver, "\n".join(notes)), encoding="utf-8")
    write_changelog_asset(new_readme)
    NEXT.write_text(NEXT_TEMPLATE, encoding="utf-8")

    if not a.no_zip:
        out_dir.mkdir(parents=True, exist_ok=True)
        n = make_zip(out_dir / zip_name, new_ver)
        print("Đã đóng gói %d file vào %s" % (n, out_dir / zip_name))
    print("Xong. Build bằng: gradlew assembleRelease  (CI có thể thêm -PverCode=N để ghi đè số build)")


if __name__ == "__main__":
    main()
