#!/usr/bin/env python3
"""Scan the source candidate for common private data and accidental binaries.

This scanner covers source files, not ignored local output or Git history.
It prints rule names and paths only, never matched private content.
"""
import argparse
import hashlib
import ipaddress
import re
from pathlib import Path


SKIP_DIRS = {'.git', '.venv', '__pycache__', 'node_modules', 'runtime', 'input',
             'library', 'evidence', 'outputs', 'build'}
FORBIDDEN_SUFFIXES = {'.apk', '.aab', '.db', '.sqlite', '.log', '.vault', '.pem', '.key', '.mp4', '.png', '.jpg', '.nvs'}
RULES = {
    'machine path': re.compile(r'/(?:Users|Volumes)/[^\s"\'<>]+'),
    'private chat': re.compile(r'Discord ' + r'thread|team ' + r'comms|BEGIN ' + r'PRIVATE KEY|BEGIN ' + r'OPENSSH PRIVATE KEY', re.I),
    'access token': re.compile(r'\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{25,}|sk-[A-Za-z0-9_-]{25,}|AKIA[A-Z0-9]{16})\b'),
    'email address': re.compile(r'\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b'),
}
IPV4 = re.compile(r'(?<![\w.])(?:\d{1,3}\.){3}\d{1,3}(?![\w.])')


def findings(path, text):
    result = []
    for name, pattern in RULES.items():
        for line in text.splitlines():
            for match in pattern.finditer(line):
                synthetic_email = name == 'email address' and str(path) == 'native/nova-library.patch' and match.group() == 'pass@' + 'example.test' and 'Enrollment e;' in line
                if not synthetic_email:
                    result.append(name)
    for line in text.splitlines():
        for match in IPV4.finditer(line):
            try:
                address = ipaddress.ip_address(match.group())
            except ValueError:
                continue
            private = address in ipaddress.ip_network('10.0.0.0/8') or address in ipaddress.ip_network('172.16.0.0/12') or address in ipaddress.ip_network('192.168.0.0/16') or address in ipaddress.ip_network('100.64.0.0/10')
            # Synthetic boundary test belongs to the complete native patch.
            fixture = str(path) == 'native/nova-library.patch' and address == ipaddress.ip_address('100.100.1.1') and 'Enrollment e;' in line
            policy_definition = str(path) == 'tools/privacy_scan.py' and (
                ('ip_network(' in line and line[match.end():].startswith('/')) or
                ('fixture =' in line and str(address) == '100.100.1.1'))
            if private and not fixture and not policy_definition:
                result.append('private network address')
    return sorted(set(result))


# Only the reviewed public demo images may bypass text scanning. A replacement,
# a copy at another path or a new binary still requires explicit review.
SHOWCASE_IMAGES = {
    'showcase/handheld-clamshell.webp': 'aa784753bedf560251469e4a5d7330256e0081653cd33dfddf830fb956c6704d',
    'showcase/handheld-crystal.webp': 'ff9adfb58a2e8fdb9e107485c8c7d759aabd06245c9c9d75d098a1a5c68ff56e',
    'showcase/media/chrono-box.webp': '793bdc5ab200b2eb7625fdc18041b063c0dcff945bddc4aff64678b4e4efb1a3',
    'showcase/media/chrono-scene.webp': 'fc1a58235277ba75e539835cce64a67544d37ed6f9a6a8510fe42171bf781a7d',
    'showcase/media/chrono-snap.webp': '70e2b819814c42dd681bb44a8a7dc230ad9afa25e9b90c954411b244ce4a2b23',
    'showcase/media/fzero-box.webp': '82797fdbbde8c57fe4571f3023ba1cb7f655b3ce3a9ba833344ed9eef8a257e1',
    'showcase/media/fzero-scene.webp': '7910789cdc928754477e0064498131ecfa8dd5b291fa2d6d70b8295800bbf156',
    'showcase/media/fzero-snap.webp': '84d5d678afdb64c9630ae4cae3d85acfaed91a17f639f6d114bf07dc4eb20245',
    'showcase/media/metroid-box.webp': 'b2fbf4f70468428d85683574f17d0bb5e033ff4c04461355664258220526ac58',
    'showcase/media/metroid-scene.webp': '0987e18baadc1a555563393106ed8700f9a2cd5f75fd97e86560804ac645dc0f',
    'showcase/media/metroid-snap.webp': 'bd667e4d21148ecaef0665e3fec1ba247db3ff86743e57a82b6ef8dc2085d038',
    'showcase/media/mgs-box.webp': 'e24c356aba57698aeab905a3c8a411c41a95086bfeb238fbc715e51e3f38db19',
    'showcase/media/mgs-scene.webp': '202dbfd6d3cb97fa8539da3ec76a133dc2ee0ed1687c993bb26c3f6cdbf1efd2',
    'showcase/media/mgs-snap.webp': 'a34a65ae729a8327d99385d2f61a22b0a0b61a7f9dea436699bacf3505fb5ff1',
    'showcase/media/oot-box.webp': '4e437e91d9d74df5df2fbefd5ca58625354c60681e14318b1e416404b9a958c0',
    'showcase/media/oot-scene.webp': '97b17156e705096f3c1b187f2044526e98e3e49c42db90be4d2770e2a668a873',
    'showcase/media/oot-snap.webp': '4b690abf1a42dfdc72109ed17516ad89e53abe75ce0920ff17a1252247322cdc',
    'showcase/media/ssx3-box.webp': '82c9113cfc0e1cadefa572ad259c4ae76334d2e9e41f6be82f2b3c064ddf2a7e',
    'showcase/media/ssx3-scene.webp': '8babaa6971218365ecf395a0223cf171933e5f5dc62c37e433ed0450ca3dd7b5',
    'showcase/media/ssx3-snap.webp': '45b7c9671e8d99967264043110f61702cdae912d0199301c252850169b3c0d0b',
    'showcase/media/taxi-box.webp': 'bb1fba0ece64a3fa5bdc56c68905c946ec507c5a311239eda3e63863c415883f',
    'showcase/media/taxi-scene.webp': '12fc450652604450baf0ee58777d1f0b8028b90879bd3897c61f4d5d07f29ac8',
    'showcase/media/taxi-snap.webp': '8be3f8ff4ae6c4634a27f6df3133566aa81d02bd7cade28fd024304e42e9deca',
    'showcase/media/tetris-box.webp': 'e90cd387493439d4fb58ccd9f14d86efab87125a71586d9492961083d8b6a001',
    'showcase/media/tetris-scene.webp': '26a1377dc9b311189ed8550dcb60b875e5885d182058a1177f63b858de9350ee',
    'showcase/media/tetris-snap.webp': '2eab6a978153784efae4719c15bd8dc39164b5da661406f3c10bef45421a1dc3',
    'showcase/og-koma.png': '3a16f55b8e5dca585e632eec908c73796cd644c3acb97c220fff207464aab864',
}


def scan(root):
    root = Path(root)
    failures = []
    for path in sorted(root.rglob('*')):
        relative = path.relative_to(root)
        if path.name == '.DS_Store':
            continue
        if any(part in SKIP_DIRS for part in relative.parts) or relative.parts[:2] == ('demo', 'generated'):
            continue
        if path.is_symlink():
            failures.append((str(relative), 'symlink outside curated source boundary'))
            continue
        if not path.is_file():
            continue
        digest = SHOWCASE_IMAGES.get(relative.as_posix())
        if digest and hashlib.sha256(path.read_bytes()).hexdigest() == digest:
            continue
        if path.suffix.lower() in FORBIDDEN_SUFFIXES or path.name.startswith('.env') or path.name == 'enrollment.json':
            failures.append((str(relative), 'private/generated artifact'))
            continue
        try:
            content = path.read_text()
        except UnicodeDecodeError:
            failures.append((str(relative), 'binary file requires explicit review'))
            continue
        failures.extend((str(relative), rule) for rule in findings(relative, content))
    return failures


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('root', nargs='?', type=Path, default=Path(__file__).resolve().parents[1])
    args = parser.parse_args()
    failures = scan(args.root)
    for path, rule in failures:
        print(f'{path}: {rule}')
    if failures:
        parser.exit(1, f'Privacy scan failed: {len(failures)} finding(s).\n')
    print('Source privacy scan passed; review the full publication diff separately.')
