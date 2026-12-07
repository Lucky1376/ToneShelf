#!/usr/bin/env python3
"""List or wrap untranslated Cyrillic Kotlin UI strings and audit the offline catalog."""

import argparse
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
RUSSIAN = re.compile("[а-яА-ЯёЁ]")
NAME = re.compile(r"[A-Za-z_][A-Za-z_0-9]*")
IGNORED = {"Русский", "неизвестный исполнитель"}
LATE_LABELS = {"SettingsOptions.kt", "EqualizerPreset.kt"}
ENUM_LABELS = re.compile(r"enum class (?:Page|LibraryTab|LibrarySort|SearchResultTab)\([^\n]*\)\s*\{[^;]*;")


def quoted_end(source, start, quote):
    return start + len(quote) + len(quoted_parts(source, start, quote)[0]) + len(quote)


def skip_token(source, cursor):
    if source.startswith("//", cursor):
        end = source.find("\n", cursor)
        return len(source) if end < 0 else end
    if source.startswith("/*", cursor):
        depth = 1
        end = cursor + 2
        while depth and end < len(source):
            if source.startswith("/*", end):
                depth += 1
                end += 2
            elif source.startswith("*/", end):
                depth -= 1
                end += 2
            else:
                end += 1
        return end
    if source[cursor] == "'":
        end = cursor + 1
        while end < len(source):
            if source[end] == "\\":
                end += 2
            elif source[end] == "'":
                return end + 1
            else:
                end += 1
        return len(source)
    if source[cursor] == '"':
        quote = '"""' if source.startswith('"""', cursor) else '"'
        return quoted_end(source, cursor, quote)
    return cursor


def brace_end(source, cursor):
    depth = 1
    while cursor < len(source):
        end = skip_token(source, cursor)
        if end != cursor:
            cursor = end
            continue
        if source[cursor] == "}":
            depth -= 1
            if depth == 0:
                return cursor
        if source[cursor] == "{":
            depth += 1
        cursor += 1
    raise ValueError("Unclosed interpolation in Kotlin string")


def quoted_parts(source, start, quote):
    begin = start + len(quote)
    cursor = begin
    args = []
    while cursor < len(source):
        if source.startswith(quote, cursor):
            if quote == '"""':
                while source[cursor + len(quote):cursor + len(quote) + 1] == '"':
                    cursor += 1
            return source[begin:cursor], args
        if quote == '"' and source[cursor] == "\\":
            cursor += 2
            continue
        if source[cursor] == "$":
            if source.startswith("${", cursor):
                end = brace_end(source, cursor + 2)
                args.append((cursor - begin, end + 1 - begin, source[cursor + 2:end]))
                cursor = end + 1
                continue
            name = NAME.match(source, cursor + 1)
            if name:
                args.append((cursor - begin, name.end() - begin, name[0]))
                cursor = name.end()
                continue
        cursor += 1
    raise ValueError(f"Unclosed Kotlin string at line {source.count(chr(10), 0, start) + 1}: {source[start:start + 90]!r}")


def transform(source, path, keys, raw_strings, wrap):
    cursor = 0
    pieces = []
    last = 0
    labels = [match.span() for match in ENUM_LABELS.finditer(source)]
    while cursor < len(source):
        if source[cursor] != '"':
            cursor = max(cursor + 1, skip_token(source, cursor))
            continue
        quote = '"""' if source.startswith('"""', cursor) else '"'
        literal, args = quoted_parts(source, cursor, quote)
        end = cursor + len(quote) * 2 + len(literal)
        prefix = source[max(0, cursor - 35):cursor]
        is_key = bool(re.search(r"\btr\(\s*$", prefix))
        translated_args = [transform(expr, path, keys, raw_strings, wrap) for _, _, expr in args]
        value = literal
        for index in reversed(range(len(args))):
            left, right, _ = args[index]
            value = value[:left] + "{" + str(index) + "}" + value[right:]
        line = source.count("\n", 0, cursor) + 1
        candidate = RUSSIAN.search(value) and value not in IGNORED
        is_deferred_label = path.name in LATE_LABELS or any(begin <= cursor < end for begin, end in labels)
        if is_key:
            keys.add(value)
        elif candidate and is_deferred_label:
            keys.add(value)
        elif candidate:
            raw_strings.add((path.name, line, value))
            if wrap and quote == '"':
                result = 'tr("' + value + '"' + "".join(", " + expr for expr in translated_args) + ")"
                keys.add(value)
                pieces.extend((source[last:cursor], result))
                last = end
                cursor = end
                continue
        for (left, right, expr), translated in reversed(list(zip(args, translated_args))):
            if expr != translated:
                literal = literal[:left] + "${" + translated + "}" + literal[right:]
        pieces.extend((source[last:cursor], quote + literal + quote))
        last = end
        cursor = end
    return "".join(pieces) + source[last:]


def kotlin_unescape(value):
    escapes = {"n": "\n", "r": "\r", "t": "\t", '"': '"', "\\": "\\", "$": "$"}
    return re.sub(r"\\(.)", lambda match: escapes.get(match[1], match[0]), value)


def catalog():
    rows = (ROOT / "src/main/resources/i18n/strings.tsv").read_text(encoding="utf-8").splitlines()
    result = {}
    for row in rows:
        if not row or row.startswith("#"):
            continue
        key, en, zh = row.split("\t")
        if key in result:
            raise ValueError(f"Duplicate translation key: {key}")
        result[key] = (en, zh)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--wrap", action="store_true", help="Wrap plain Russian literals. Review grammar, domain values, and enum labels.")
    parser.add_argument("--audit", action="store_true", help="Fail if any used catalog key is absent or has mismatched placeholders.")
    parser.add_argument("--keys", action="store_true", help="Print all keys used by tr and any remaining Cyrillic messages.")
    parser.add_argument("--keys-json", action="store_true", help="Print keys as JSON for catalog tooling.")
    args = parser.parse_args()
    keys, raw_strings = set(), set()
    for path in sorted((ROOT / "src/main/kotlin").rglob("*.kt")):
        source = path.read_text(encoding="utf-8")
        try:
            result = transform(source, path, keys, raw_strings, args.wrap)
        except ValueError as error:
            raise SystemExit(f"{path.name}: {error}")
        if args.wrap and result != source:
            if "tr(" in result and "import pixelplayer.desktop.i18n.tr" not in result:
                result = re.sub(r"^(\ufeff?package [^\n]+)\n", r"\1\n\nimport pixelplayer.desktop.i18n.tr\n", result, count=1)
            path.write_text(result, encoding="utf-8", newline="\n")
    keys = {kotlin_unescape(key) for key in keys}
    if args.keys_json:
        print(json.dumps(sorted(keys | {kotlin_unescape(raw) for _, _, raw in raw_strings}), ensure_ascii=False))
    elif args.keys:
        for key in sorted(keys | {kotlin_unescape(raw) for _, _, raw in raw_strings}):
            print(key)
    elif args.audit:
        translations = catalog()
        missing = keys - translations.keys()
        placeholders = re.compile(r"\{\d+}")
        mismatches = {
            key for key in keys & translations.keys()
            if any(set(placeholders.findall(key)) != set(placeholders.findall(value)) for value in translations[key])
        }
        for key in sorted(missing):
            print(f"Missing translation: {key}")
        for key in sorted(mismatches):
            print(f"Placeholder mismatch: {key}")
        for path, line, value in sorted(raw_strings):
            print(f"Unwrapped text {path}:{line}: {value}")
        print(f"{len(keys)} literal references, {len(translations)} catalog entries")
        return int(bool(missing or mismatches or raw_strings))
    else:
        for path, line, value in sorted(raw_strings):
            print(f"{path}:{line}: {value}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
