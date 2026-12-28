"""Set the desktop version for one OS release without changing the other platforms."""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def replace(path, pattern, value):
    file = ROOT / path
    text, count = re.subn(pattern, value, file.read_text(encoding='utf-8'), count=1)
    if count != 1:
        raise SystemExit(f'Could not set the version in {path}')
    file.write_text(text, encoding='utf-8')


def main(version, built):
    if not re.fullmatch(r'\d+\.\d+\.\d+', version):
        raise SystemExit(f'Invalid version {version}')
    replace('package.json', r'"version": "[^"]+"', f'"version": "{version}"')
    replace('src-tauri/tauri.conf.json', r'"version": "[^"]+"', f'"version": "{version}"')
    replace('src-tauri/Cargo.toml', r'(?m)^version = "[^"]+"', f'version = "{version}"')
    replace('src-tauri/Cargo.lock', r'name = "trim-playlist"\r?\nversion = "[^"]+"', f'name = "trim-playlist"\nversion = "{version}"')
    replace('player/download/downloads.js', r"const APP_VERSION = '[^']+';", f"const APP_VERSION = '{version}';")
    replace('player/download/downloads.js', r'const APP_BUILT = \d+;', f'const APP_BUILT = {int(built)};')
    replace('pc/app/app_update.py', r'APP_VERSION = "[^"]+"', f'APP_VERSION = "{version}"')
    replace('pc/app/app_update.py', r'APP_BUILT = \d+', f'APP_BUILT = {int(built)}')
    assert json.loads((ROOT / 'package.json').read_text(encoding='utf-8'))['version'] == version


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
