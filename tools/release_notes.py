#!/usr/bin/env python3
"""
Turn the app's "What's new" pop-up into release notes, so they are written
once. Reads it as it is at a commit or tag:

  tools/release_notes.py v1.0.1 1.0.1 play     every language, as Google Play's API takes them
  tools/release_notes.py v1.0.1 1.0.1 en-GB    one language, for F-Droid and GitHub

Fails, saying why, if the pop-up wasn't written for that version or is longer
than the stores take.
"""

import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

POPUP = "app/src/main/java/dev/heyari/ari/ui/whatsnew/WhatsNew.kt"
LANGUAGES = {"en-GB": "values", "it-IT": "values-it"}
# Google Play's limit and F-Droid's.
MAX_CHARS = 500


def read(ref: str, path: str) -> str:
    return subprocess.run(["git", "show", f"{ref}:{path}"], check=True, capture_output=True, text=True).stdout


def unescape(text: str) -> str:
    """Undo Android's string escapes, such as \\' and \\u203a."""
    return re.sub(
        r"\\(?:u([0-9a-fA-F]{4})|(.))",
        lambda m: chr(int(m[1], 16)) if m[1] else {"n": " ", "t": " "}.get(m[2], m[2]),
        text,
    )


def notes(ref: str, version: str) -> dict[str, str]:
    source = read(ref, POPUP)
    written_for = re.search(r'const val VERSION = "([^"]*)"', source)[1]
    if written_for != version:
        sys.exit(
            f"""No "What's new" message has been prepared for {version}. The one in the app is for {written_for}.\n"""
            f"Write it in {POPUP} and the strings.xml files, set VERSION to {version}, then commit and push it."
        )
    items = re.findall(r"WhatsNewItem\(\s*[\w.]+,\s*R\.string\.(\w+),\s*R\.string\.(\w+),?\s*\)", source)
    if not items:
        sys.exit(f"""The "What's new" message for {version} is empty. Add its items in {POPUP}.""")
    prefix = f"whats_new_{version.replace('.', '_')}_"
    old = [name for item in items for name in item if not name.startswith(prefix)]
    if old:
        sys.exit(
            f"""The "What's new" message says it is for {version}, but still shows {old[0]}.\n"""
            f"Strings for {version} are named {prefix}..."
        )

    result = {}
    for language, folder in LANGUAGES.items():
        path = f"app/src/main/res/{folder}/strings.xml"
        strings = {s.get("name"): unescape("".join(s.itertext())) for s in ET.fromstring(read(ref, path)).iter("string")}
        missing = [name for item in items for name in item if not strings.get(name)]
        if missing:
            sys.exit(f"""The "What's new" message for {version} isn't finished: {path} has no {missing[0]}.""")
        text = "\n".join(f"• {strings[title].rstrip('.')}. {strings[body]}" for title, body in items)
        if len(text) > MAX_CHARS:
            sys.exit(
                f"""The "What's new" message for {version} is {len(text)} characters in {language}. """
                f"Google Play and F-Droid take {MAX_CHARS}, so shorten it by {len(text) - MAX_CHARS}."
            )
        result[language] = text
    return result


if __name__ == "__main__":
    if len(sys.argv) != 4 or sys.argv[3] not in ("play", *LANGUAGES):
        sys.exit(f"usage: {sys.argv[0]} <commit or tag> <version> play|{'|'.join(LANGUAGES)}")
    ref, version, form = sys.argv[1:]
    by_language = notes(ref, version)
    if form == "play":
        print(json.dumps([{"language": language, "text": text} for language, text in by_language.items()]))
    else:
        print(by_language[form])
