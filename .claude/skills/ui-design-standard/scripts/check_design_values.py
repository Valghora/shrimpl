#!/usr/bin/env python3
"""Fails when a value in the design documents and its constant in the code differ, or the code has a value of its own.

  check_design_values.py                    this skill's own tables against its code in assets/
  check_design_values.py docs/DESIGN.md     that, and the project's design document against the project's code
  check_design_values.py docs/DESIGN.md --code app/src/main ...
                                            that, and every size and color in the Kotlin and XML under these folders:
                                            each has to be in a table, here or in the project's document

The project's document is read for tables with these headers, in backticks what the code calls it:

  | Standard | Value | In the code |            `listPane` | 412 | `LIST_PANE_WIDTH` in `Navigation.kt`
  | <anything else> | Value | In the code |     the project's own value, which this standard doesn't have
  | Standard | Decided | Code now | Where |     a value the code doesn't follow yet: the row must go once it does

- Several constants with one value are separated by a semicolon.
- A file is named by as much of the end of its path as makes it the only one.
- A value is a number (dp or sp), "fully round", or hex colors in the order the code has them.
- A file alone, without a constant, is one whose hex colors are compared, such as a drawable.
- A row whose last cell names no constant is only counted, as nothing can check it.

Only values with a name in the code can be compared with a table. With --code a size without one passes when a table has that
number, whatever for: whether it is the right one in that place is for the review. A text size needs a named constant with a row, as
texts have styles. Exits 1 when a value differs or is in no table, 2 when a document or folder is missing.
"""
import re
import subprocess
import sys
from pathlib import Path

SKILL = Path(__file__).resolve().parent.parent
HEX = re.compile(r"#(?:[0-9A-Fa-f]{2})?([0-9A-Fa-f]{6})\b|0x[0-9A-Fa-f]{2}([0-9A-Fa-f]{6})\b")
NUMBER = re.compile(r"\d+(?:\.\d+)?")
NAMED = re.compile(r"`([^`]+)` in `([^`]+)`")
# Android's window size classes, which code names instead of writing the number.
CLASSES = {"WIDTH_DP_MEDIUM": "600", "WIDTH_DP_EXPANDED": "840", "WIDTH_DP_LARGE": "1200", "WIDTH_DP_EXTRA_LARGE": "1600",
           "HEIGHT_DP_MEDIUM": "480", "HEIGHT_DP_EXPANDED": "900"}

# A size in the code: 12.dp, 11.sp, SIDE_DP = 16, dp(16), dp(context, 16), "16dp" in XML, <dimen>16dp</dimen>.
SIZE = re.compile(r"""(?<![\w.])(?P<kotlin>\d+(?:\.\d+)?)f?\.(?P<unit>dp|sp)\b|\b\w+_(?:DP|SP)\s*(?::\s*\w+\s*)?=\s*(?P<constant>\d+(?:\.\d+)?)f?\b(?!\s*[-+*/.])
                      |\bdp\((?:\w+,\s*)?(?P<call>\d+(?:\.\d+)?)f?\)
                      |[">](?P<xml>\d+(?:\.\d+)?)(?P<xmlunit>dp|dip|sp)["<]""", re.X)
COLOR_COLUMNS = {"Light", "Dark", "Pastel", "Deep", "Muted", "Bright", "Darkest"}

problems, checked, unchecked = [], 0, 0
# What the tables have: sizes, colors, and the constants a row of the project's document names, as (path, name).
sizes, colors, in_a_row = set(), set(), set()


def differs(where, message):
    problems.append(f"{where}: {message}")


def tables(path):
    """Every table of a Markdown file as (header cells, [(line number, cells)])."""
    found, rows, header = [], None, None
    for number, line in enumerate(path.read_text(encoding="utf-8").split("\n"), 1):
        cells = [c.strip().replace(r"\|", "|") for c in re.split(r"(?<!\\)\|", line.strip().strip("|"))] if line.lstrip().startswith("|") else None
        if cells is None:
            header = rows = None
        elif header is None:
            header, rows = cells, []
            found.append((header, rows))
        elif not re.fullmatch(r"[-:| ]+", line.strip()):
            rows.append((number, cells))
    return found


def value_of(text):
    """What a cell or a declaration says: hex colors, "fully round" or its first number."""
    colors = [(a or b).upper() for a, b in HEX.findall(text)]
    if colors:
        return " ".join("#" + c for c in colors)
    for name, number in CLASSES.items():
        if name + "_LOWER_BOUND" in text:
            return number
    if "CircleShape" in text or "fully round" in text:
        return "fully round"
    number = NUMBER.search(text)
    return number.group().removesuffix(".0") if number else None


def declared(source, name):
    """The value [name] is given in Kotlin source: a constant, a property or an enum entry."""
    match = re.search(rf"\b(?:val|var)\s+{re.escape(name)}\b[^=\n]*=\s*(.+)", source) or re.search(rf"^\s*{re.escape(name)}(\(.+)", source, re.M)
    return value_of(match.group(1)) if match else None


def known(header, cells):
    """Remembers the values in a table's row for [check_code]."""
    for title, cell in zip(header, cells):
        if title in COLOR_COLUMNS or title in ("Value", "Corners"):
            if HEX.search(cell):
                colors.update((a or b).upper() for a, b in HEX.findall(cell))
            else:
                sizes.update(float(n) for n in re.findall(r"(?<![\w.#])\d+(?:\.\d+)?(?![\w.]*\d|\s?%|:1)", cell))


# ----- The skill's own tables and assets -----

def check_skill():
    global checked
    kotlin = {f.name: f.read_text(encoding="utf-8") for f in (SKILL / "assets/compose").glob("*.kt")}
    views = "".join(f.read_text(encoding="utf-8") for f in sorted((SKILL / "assets/views/values").glob("*.xml")))
    night = (SKILL / "assets/views/values-night/design_colors.xml").read_text(encoding="utf-8")
    snake = lambda name: re.sub(r"(?<!^)(?=[A-Z])|(?<=e)(?=\d)", "_", name).lower()

    def resource(xml, name):
        match = re.search(rf'name="design_{name}">([^<]+)<', xml)
        return value_of(match.group(1)) if match else None

    def same(where, name, value, *others):
        global checked
        checked += 1
        for place, other in others:
            if other != value:
                differs(where, f"{name} is {value} here and {other} in {place}")

    standard, constants = {}, kotlin["DesignSizes.kt"]
    for path in sorted((SKILL / "references").glob("*.md")):
        for header, rows in tables(path):
            for number, cells in rows:
                where, name = f"{path.name}:{number}", cells[0].strip("`")
                known(header, cells)
                if header[:2] == ["Name", "Value"] and cells[0].startswith("`"):
                    standard[name] = value_of(cells[1])
                    same(where, name, standard[name], ("DesignSizes.kt", declared(constants, name)), ("design_sizes.xml", resource(views, snake(name))))
                elif header[:2] == ["Status", "Pastel"]:
                    colors = [value_of(c) for c in cells[1:6]]
                    standard[name] = " ".join(colors)
                    pastel, deep, muted, bright, darkest = colors
                    key = name.lower()
                    for role, light, dark in (("card", pastel, muted), ("card_text", deep, pastel), ("card_accent", deep, bright),
                                              ("badge", pastel, bright), ("on_badge", deep, darkest), ("on_surface", deep, pastel)):
                        same(where, f"{name} {role}", light, ("values", resource(views, f"{key}_{role}")))
                        same(where, f"{name} {role}", dark, ("values-night", resource(night, f"{key}_{role}")))
                    same(where, name, standard[name], ("StatusColors.kt", declared(kotlin["StatusColors.kt"], name.upper())))
                elif header[:3] == ["Role", "Light", "Dark"]:
                    light, dark = re.split(r"private val DarkPalette", kotlin["DesignTheme.kt"])
                    for theme, source, xml, cell in (("light", light, views, cells[1]), ("dark", dark, night, cells[2])):
                        match = re.search(rf"\b{name} = (Color\(\w+\))", source)
                        same(where, f"{name} ({theme})", value_of(cell), ("DesignTheme.kt", value_of(match.group(1)) if match else None),
                             (f"design_colors.xml ({theme})", resource(xml, snake(name))))
                elif header[:2] == ["Role", "Corners"]:
                    standard[name] = value_of(cells[1])
                    shapes = kotlin["DesignShapes.kt"]
                    code = declared(shapes, "itemRadius") if name in ("Item", "inGroup") else declared(shapes, name)
                    others = [("DesignShapes.kt", code)]
                    if name not in ("Pill", "inGroup"):
                        others.append(("design_sizes.xml", resource(views, "corner_" + snake(name))))
                    same(where, name, standard[name], *others)
    for name in re.findall(r"val (\w+) = ", constants):
        if name not in standard:
            differs("DesignSizes.kt", f"{name} is in no table of references/")
    return standard


# ----- The project's design document -----

def check_document(path, standard):
    global checked, unchecked
    root = Path(subprocess.run(["git", "rev-parse", "--show-toplevel"], cwd=path.parent, capture_output=True, text=True).stdout.strip() or path.parent)
    listed = subprocess.run(["git", "ls-files", "--cached", "--others", "--exclude-standard"], cwd=root, capture_output=True, text=True).stdout.split("\n")
    files = [f for f in listed if f.endswith((".kt", ".java", ".xml"))]
    sources = {}

    def code_value(where, name, file):
        matches = [f for f in files if f == file or f.endswith("/" + file)]
        if len(matches) != 1:
            differs(where, f"{file} names {len(matches)} files: " + ", ".join(matches[:3]))
            return None
        source = sources.setdefault(matches[0], (root / matches[0]).read_text(encoding="utf-8"))
        in_a_row.add((matches[0], name))
        value = declared(source, name) if name else value_of(source)
        if value is None:
            differs(where, f"{name} isn't in {file}")
        return value

    def constants(cell):
        named = NAMED.findall(cell)
        return named or [(None, f) for f in re.findall(r"`([^` ]+\.xml)`", cell)]

    for header, rows in tables(path):
        for number, cells in rows:
            where, name = f"{path.name}:{number}", cells[0].strip("`")
            known(header, cells)
            if header[1:3] == ["Value", "In the code"]:
                value = value_of(cells[1])
                if header[0] == "Standard" and standard.get(name) != value:
                    differs(where, f"{name} is {value} here and {standard.get(name)} in the standard")
                if not constants(cells[2]):
                    unchecked += 1
                for constant, file in constants(cells[2]):
                    checked += 1
                    code = code_value(where, constant, file)
                    if code is not None and code != value:
                        differs(where, f"{name} is {value} here and {code} in {file}" + (f" ({constant})" if constant else ""))
            elif header[:4] == ["Standard", "Decided", "Code now", "Where"]:
                decided, now = value_of(cells[1]), value_of(cells[2])
                if name in standard and standard[name] != decided:
                    differs(where, f"{name} is {decided} here and {standard[name]} in the standard")
                if not constants(cells[3]):
                    unchecked += 1
                for constant, file in constants(cells[3]):
                    checked += 1
                    code = code_value(where, constant, file)
                    if code == decided:
                        differs(where, f"{constant} in {file} follows the standard now, so this row can go")
                    elif code is not None and code != now:
                        differs(where, f"{constant} in {file} is {code} now, not {now}")


# ----- Every size and color in the project's code -----

def check_code(folders):
    global checked
    files = [(folder, f) for folder in folders for f in sorted(folder.rglob("*")) if f.suffix in (".kt", ".xml")]
    roots = {f: subprocess.run(["git", "rev-parse", "--show-toplevel"], cwd=f, capture_output=True, text=True).stdout.strip() for f in folders}
    for folder, file in files:
        path = file.relative_to(roots[folder] or folder).as_posix()
        # A drawable's black is a placeholder: the icon is tinted where it is shown.
        placeholder = {"000000"} if "/drawable" in path else set()
        # A comment starts after a space, unlike the "/*" in the text "image/*".
        text = re.sub(r"(?<!\S)/\*.*?\*/|<!--.*?-->", lambda m: "\n" * m.group().count("\n"), file.read_text(encoding="utf-8"), flags=re.S)
        for number, line in enumerate(text.split("\n"), 1):
            line = re.sub(r"(?<![:\"'])//.*", "", line)
            constant = re.search(r"\b(?:val|var)\s+(\w+)|^\s*([A-Z]\w*)\(", line)
            if constant and (path, constant.group(1) or constant.group(2)) in in_a_row:
                continue
            for match in SIZE.finditer(line):
                checked += 1
                size = float(match["kotlin"] or match["constant"] or match["call"] or match["xml"])
                if "sp" in (match["unit"], match["xmlunit"]):
                    differs(f"{path}:{number}", f"{match.group()} is a text size of its own: use a style, or a constant with a row in the design document")
                elif size and size not in sizes:
                    differs(f"{path}:{number}", f"{match.group()} is in no table of the design documents")
            # An alpha put on a color that is worked out isn't a color.
            for a, b in HEX.findall(re.sub(r"0x[Ff]{2}0{6}\.toInt\(\) or", "", line)):
                checked += 1
                if (a or b).upper() not in colors | placeholder:
                    differs(f"{path}:{number}", f"#{(a or b).upper()} is in no table of the design documents")


def main():
    arguments = sys.argv[1:]
    split = arguments.index("--code") if "--code" in arguments else len(arguments)
    documents, folders = [Path(a) for a in arguments[:split]], [Path(a) for a in arguments[split + 1:]]
    for path, there in [(d, d.is_file()) for d in documents] + [(f, f.is_dir()) for f in folders]:
        if not there:
            print(f"check_design_values: no such document or folder: {path}")
            sys.exit(2)
    standard = check_skill()
    for document in documents:
        check_document(document.resolve(), standard)
    check_code([f.resolve() for f in folders])
    for problem in problems:
        print(f"check_design_values: {problem}")
    note = f", {unchecked} without a name in the code" if unchecked else ""
    print(f"check_design_values: {checked} values compared, {len(problems)} differ{note}")
    sys.exit(1 if problems else 0)


main()
