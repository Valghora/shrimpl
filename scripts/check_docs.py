#!/usr/bin/env python3
"""Checks the project's own documents against the specs and the repository, so they can't drift apart
unnoticed (the code-side twin is scripts/check_comments.sh).

  scripts/check_docs.py                 fail on undefined requirement IDs, missing paths and missing cited
                                        sections, and on windows the code opens that docs/DESIGN.md has no row
                                        for; report UI text the specs quote that no string resource has
  scripts/check_docs.py --diff <base>   also warn about narration and dates in document lines added since <base>

Exits 1 when a check fails, 2 when <base> isn't a commit here (fetch it first, e.g. git fetch origin develop).
"""
import html
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

# An unknown base would end the diff check in a traceback, so stop with one line before any check runs.
if len(sys.argv) >= 2 and sys.argv[1] == "--diff":
    if len(sys.argv) < 3:
        sys.exit(f"usage: {sys.argv[0]} --diff <base>")
    if subprocess.run(["git", "rev-parse", "--verify", "-q", f"{sys.argv[2]}^{{commit}}"], cwd=ROOT,
                      capture_output=True).returncode != 0:
        print(f"check_docs: unknown base {sys.argv[2]}; fetch it first (git fetch origin develop)")
        sys.exit(2)

# ----- Settings -----
# The project's own documents. Vendored skills and references are upstream's and aren't checked.
DOCS = ["AGENTS.md", "docs/*.md", ".claude/skills/code-comments/SKILL.md", ".claude/skills/accessibility/SKILL.md",
        ".claude/skills/ui-design-standard/SKILL.md", ".claude/skills/ui-design-standard/references/*.md"]
# Checked, but only reported: the public README is reworked separately.
REPORT_ONLY = ["README.md"]
SPECS = ["docs/SHRIMPL_SPEC.md", "docs/TEMPLATE_SPEC.md"]
DEFINITION = re.compile(r"^(?:#+\s+|\s*-\s+)([RT]\d+(?:\.\d+)*)\b")
# Only dotted IDs: a bare "R8" is as often the R8 shrinker as the requirement group.
DOTTED = re.compile(r"\b([RT]\d+(?:\.\d+)+)\b")
# Text the specs quote that is Android's, not ours, so no resource of ours has it.
PLATFORM_TEXT = {"Install unknown apps", "Don't allow"}
STRING_RESOURCES = ["shrimpl/src/main/res/values/strings.xml", "shrimpl/src/standard/res/values/strings.xml",
                    "shrimpl/src/play/res/values/strings.xml", "template/src/main/res/values/strings.xml",
                    "webapp-runtime/src/main/res/values/strings.xml", "apk-builder/src/main/res/values/strings.xml"]
# Dates belong in these documents (when a finding was made, a decision taken, a figure researched).
DATED_DOCS = {"docs/BUILD_NOTES.md", "docs/TODO.md", "docs/GOOGLEBOOKS.md"}
NARRATION = re.compile(
    r"\b(previously|used to be|was (changed|added|removed|renamed|replaced|moved)|"
    r"were (changed|added|removed|renamed|replaced|moved)|now uses|has been (changed|replaced|renamed)|"
    r"instead of the old|as requested)\b", re.I)
DESIGN = "docs/DESIGN.md"
# What opens a page, sheet, popup, dialog or menu in Shrimpl and in the template: Compose's, Android's and our own.
WINDOW = re.compile(r"(?<![\w.])(entry<(?P<key>\w+)>(?=\s*[({])|(?:(?P<dialog>AlertDialog|AlertDialog\.Builder|BasicAlertDialog|WideDialog|SettingDialog|MaterialAlertDialogBuilder|TimePickerDialog|DatePickerDialog)"
                    r"|Dialog|Popup|PopupWindow|CenteredPopup|ModalBottomSheet|FullSheet|BottomSheetDialog|ComponentDialog|ListPopupWindow"
                    r"|PopupMenu|DropdownMenu|DropdownMenuPopup|ExposedDropdownMenu|AppMenu)(?=\())")
# Our own that only pass on what their caller shows, and the class behind a site's windows, which opens them in `show`.
WINDOW_HELPERS = {"FullSheet", "CenteredPopup", "PopupWindow", "WideDialog", "SettingDialog", "AppMenu"}
NOT_A_WINDOW = {("webapp-runtime/src/main/java/com/valghora/shrimpl/runtime/SiteActivity.kt", "Popup")}
DATE = re.compile(r"\b20\d\d-\d\d-\d\d\b")
# Paths the documents name on purpose although they aren't in the repository, each with why.
# The checking tools name sample IDs, paths and sections in their own usage text.
DOCS_AND_SCRIPTS_SELF = {"scripts/check_docs.py", "scripts/check_comments.sh", "scripts/spec_map.sh"}
NOT_IN_REPOSITORY = {
    "docs/testing.md": "the testing-setup skill's suggested file, which this project doesn't create (docs/DEVIATIONS.md)",
    "gradle/verification-metadata.xml": "the workflows copy gradle/release-verification-metadata.xml there before building (docs/BUILD_NOTES.md)",
}

fail = False


def problem(msg):
    global fail
    print(f"check_docs: {msg}")
    fail = True


def expand(patterns):
    return sorted({p.relative_to(ROOT).as_posix() for pat in patterns for p in ROOT.glob(pat) if p.is_file()})


def strip_code_blocks(text):
    """Blanks fenced code blocks, keeping line numbers, so shell examples aren't read as prose."""
    out, fenced = [], False
    for line in text.split("\n"):
        if line.lstrip().startswith("```"):
            fenced = not fenced
            out.append("")
        else:
            out.append("" if fenced else line)
    return out


tracked = subprocess.run(["git", "ls-files"], cwd=ROOT, capture_output=True, text=True, check=True).stdout.split()
tracked_set = set(tracked)
tracked_dirs = {str(Path(t).parent) for t in tracked} | {d for t in tracked for d in
                                                        (str(p) for p in Path(t).parents)}


BUILD_OUTPUT = re.compile(r"(^|/)build/")


def path_exists(path):
    """Tracked files and folders only, so the answer is the same in a fresh checkout as after a build.
    Gradle output (any path through a build/ folder) is generated, and not checked."""
    path = os.path.normpath(path.rstrip("/"))
    return path in tracked_set or path in tracked_dirs or bool(BUILD_OUTPUT.search(path))


def in_skill(rel, path):
    """A path a skill's document names from the skill's own folder, which works when copied alone."""
    skill = re.match(r"\.claude/skills/[^/]+/", rel)
    return bool(skill) and re.match(r"(scripts|assets|references)/", path) is not None and path_exists(skill.group() + path)


def suffix_exists(path):
    """A partial path such as ui/common/Notice.kt: some tracked file ends with it."""
    return any(t == path or t.endswith("/" + path) for t in tracked)


defined = set()
for spec in SPECS:
    for line in (ROOT / spec).read_text(encoding="utf-8").split("\n"):
        m = DEFINITION.match(line)
        if m:
            defined.add(m.group(1))

LINK = re.compile(r"\[[^\]]*\]\(([^)\s]+)\)")
CODE = re.compile(r"`([^`]+)`")
ROOTED = ("docs/", "scripts/", ".github/", ".claude/", "shrimpl/", "template/", "webapp-runtime/", "core/", "core-apk/", "plugin-api/", "apk-builder/", "gradle/")
# A partial path or file name of the repository's own sources. Not .md, .json or .txt: documents name
# upstream files, files inside a built APK and CI artifacts by those.
FILE_LIKE = re.compile(r"^(\.\./)*[\w.-]+(/[\w.-]+)*\.(kt|kts|sh|py|yml|yaml|xml|toml|properties|keep)$")


def check_file(rel, report_only):
    lines = strip_code_blocks((ROOT / rel).read_text(encoding="utf-8"))
    say = (lambda m: print(f"check_docs: report: {m}")) if report_only else problem
    for n, line in enumerate(lines, 1):
        where = f"{rel}:{n}"
        # 1. Requirement IDs are defined.
        for id_ in DOTTED.findall(line):
            if id_ not in defined:
                say(f"{where} cites {id_}, which the specs don't define")
        # 2. Links and repository paths exist.
        for target in LINK.findall(line):
            if re.match(r"^[a-z]+:", target) or target.startswith("#"):
                continue
            target = target.split("#")[0]
            if not path_exists((Path(rel).parent / target).as_posix()):
                say(f"{where} links to {target}, which doesn't exist")
        for token in CODE.findall(line):
            token = token.strip()
            if any(c in token for c in "<>*{} $=|") or "..." in token or token in NOT_IN_REPOSITORY:
                continue  # a pattern, placeholder or command, not a path
            if token.startswith("../"):
                if not path_exists((Path(rel).parent / token).as_posix()):
                    say(f"{where} names {token}, which doesn't exist")
            elif token.startswith(ROOTED) and "/" in token:
                if not path_exists(token) and not in_skill(rel, token):
                    say(f"{where} names {token}, which doesn't exist")
            elif FILE_LIKE.match(token) and not suffix_exists(token):
                say(f"{where} names {token}, which no tracked file matches")
        for path in re.findall(r"(?<![\w/`.-])((?:docs|scripts)/[\w./-]+\.\w+)", line):
            if path not in NOT_IN_REPOSITORY and not path_exists(path.rstrip(".")) and not in_skill(rel, path):
                say(f"{where} names {path}, which doesn't exist")


for rel in expand(DOCS):
    check_file(rel, report_only=False)
for rel in expand(REPORT_ONLY):
    check_file(rel, report_only=True)

# 3. Every other tracked text file of the project's own (build files, manifests, scripts, resources,
# assets): the requirement IDs and docs/ or scripts/ paths it names resolve. Kotlin is check_comments.sh's.
OTHER_FILES = re.compile(r"(\.(kts|sh|yml|yaml|py|toml|properties|xml|aidl|js|pro|keep|gitignore)|/\.gitignore|^\.gitignore)$")
for rel in tracked:
    if (not OTHER_FILES.search(rel) or rel.startswith(".claude/references/") or rel in DOCS_AND_SCRIPTS_SELF
            or (rel.startswith(".claude/skills/") and rel not in DOCS)):
        continue
    for n, line in enumerate((ROOT / rel).read_text(encoding="utf-8", errors="replace").split("\n"), 1):
        for id_ in DOTTED.findall(line):
            if id_ not in defined:
                problem(f"{rel}:{n} cites {id_}, which the specs don't define")
        for path in re.findall(r"(?<![\w/`.-])((?:docs|scripts)/[\w./-]+\.\w+)", line):
            if path not in NOT_IN_REPOSITORY and not path_exists(path.rstrip(".")):
                problem(f"{rel}:{n} names {path}, which doesn't exist")

# 4. File names that comments give, alone or as partial paths ("proguard-rules.pro",
# "keepRules/shell-service.keep"), match a tracked file. Comments only: code's string literals name files
# the code writes or reads at run time.
SOURCE_NAME = re.compile(r"(?<![\w/.$-])((?:\.\./)*[\w-]+(?:/[\w.-]+)*\.(?:kt|kts|java|xml|pro|keep|toml|properties|sh|py|yml|yaml|js|aidl))(?![\w(])")
HASH_COMMENTS = re.compile(r"\.(sh|py|toml|properties|yml|yaml|pro|keep)$|(^|/)\.gitignore$")


def comment_text(rel, line):
    """The comment part of a source line, or "" when it has none."""
    stripped = line.strip()
    if HASH_COMMENTS.search(rel):
        return line.split("#", 1)[1] if "#" in line else ""
    if rel.endswith(".xml"):
        # A comment's first line, or a later line of one that isn't markup.
        return line.split("<!--", 1)[1] if "<!--" in line else ("" if stripped.startswith("<") else line)
    if stripped.startswith(("*", "/*")):
        return stripped
    return line.split("//", 1)[1] if re.search(r'(^|[^:"])//', line) and line.count('"', 0, line.find("//")) % 2 == 0 else ""


for rel in [t for t in tracked if (t.endswith(".kt") or OTHER_FILES.search(t)) and not t.startswith(".claude/")
            and t not in DOCS_AND_SCRIPTS_SELF]:
    for n, line in enumerate((ROOT / rel).read_text(encoding="utf-8", errors="replace").split("\n"), 1):
        for name in SOURCE_NAME.findall(comment_text(rel, line)):
            if name.startswith("../") or "/build/" in f"/{name}":
                continue
            if not suffix_exists(name):
                problem(f"{rel}:{n} names {name}, which no tracked file matches")

# 5. Sections cited by name ('docs/BUILD_NOTES.md, "Robolectric"', 'BUILD_NOTES, "Emulator"') exist, as a
# heading or a bold label, in documents and in the code's comments alike.
SECTION_CITE = re.compile(r'(?:docs/)?([A-Z][A-Z_]{3,})(?:\.md)?(?:\]\([^)]*\))?,? +\(?"([^"]+)"')
doc_names = {Path(d).stem: d for d in expand(["docs/*.md"])}
# The design skill's references are cited by their file names alone ('color.md, "Status"').
REFERENCE_CITE = re.compile(r'(?:references/)?\b([a-z][a-z-]+)\.md`?,? +\(?"([^"]+)"')
doc_names |= {Path(d).stem: d for d in expand([".claude/skills/ui-design-standard/references/*.md"])}
for rel in [t for t in tracked if (t.endswith((".kt", ".md")) or OTHER_FILES.search(t))
            and not t.startswith(".claude/references/") and t not in DOCS_AND_SCRIPTS_SELF]:
    if rel.startswith(".claude/skills/") and rel not in DOCS:
        continue
    for n, line in enumerate((ROOT / rel).read_text(encoding="utf-8", errors="replace").split("\n"), 1):
        for name, section in SECTION_CITE.findall(line) + REFERENCE_CITE.findall(line):
            if name not in doc_names:
                continue
            text = (ROOT / doc_names[name]).read_text(encoding="utf-8")
            labels = re.findall(r"^#+\s+(.+)$", text, re.M) + re.findall(r"\*\*([^*]+)\*\*", text)
            if not any(l.lower().startswith(section.lower()) for l in labels):
                say = (lambda m: print(f"check_docs: report: {m}")) if rel in REPORT_ONLY else problem
                say(f"{rel}:{n} cites the section \"{section}\" of {doc_names[name]}, which has no such heading")

# 6. UI text the specs quote that no string resource has (a report: some quoted text is a site's or the
# platform's, not ours). A resource's placeholders (%1$s) match anything, as does the spec's <name>.
resources = []
for res in STRING_RESOURCES:
    for value in re.findall(r"<string[^>]*>(.*?)</string>", (ROOT / res).read_text(encoding="utf-8"), re.S):
        value = html.unescape(value).replace("\\'", "'").replace('\\"', '"').replace("\\n", " ")
        resources.append(re.sub(r"\s+", " ", value).strip())


def as_pattern(text, placeholder):
    parts = re.split(r"(%\d*\$?[sd]|<[^>]+>)", text)
    return "".join(placeholder if re.fullmatch(r"%\d*\$?[sd]|<[^>]+>", p) else re.escape(p) for p in parts)


# In the specs a resource's placeholder is written <name>, or as a sample value that starts with a capital
# or a digit ("Fix Example", "(2 of 3)"), so "Update available" doesn't pass for "Update %1$s".
SAMPLE = r"(?:<[^>]+>|[A-Z0-9][\w.'-]*(?: [A-Z][\w.'-]*)*)"


# A resource that is mostly placeholders ("%1$s", "%1$s (%2$s)") would match any quote; it needs some text.
resources = [r for r in resources if len(re.sub(r"%\d*\$?[sd]|\W", "", r)) >= 3]
resource_patterns = [re.compile(as_pattern(r, SAMPLE)) for r in resources]
missing = []
for spec in SPECS:
    text = "\n".join(strip_code_blocks((ROOT / spec).read_text(encoding="utf-8")))
    # A cited section's name is no UI text.
    text = SECTION_CITE.sub("", REFERENCE_CITE.sub("", re.sub(r"\n +", " ", text)))
    for quoted in re.findall(r'"([A-Z][^"\n]{2,})"', text):
        quoted = re.sub(r"\s+", " ", quoted).strip()
        if quoted in PLATFORM_TEXT:
            continue
        probe = re.compile(as_pattern(quoted, ".*"))
        if not any(p.fullmatch(quoted) or probe.fullmatch(r) or quoted in r for p, r in
                   zip(resource_patterns, resources)):
            missing.append(f"{spec}: \"{quoted}\"")
for m in sorted(set(missing)):
    print(f"check_docs: report: no string resource has {m}")

# 7. Every page, sheet, popup, dialog and menu the code opens has a row in DESIGN's tables that end in "In the code",
# which names the function or class around it, or a page's key, and no row names one that opens nothing.
DECLARATION = re.compile(r"(\s*)(?:@\w+(?:\([^)]*\))?\s+)*(?:(?:private|internal|public|override|suspend|inline|inner|data|sealed|open|abstract)\s+)*"
                         r"(?:fun\s+(?:<[^>]+>\s*)?(?:[\w<>.]+\.)?(\w+)\s*\(|(?:class|object)\s+(\w+))")


def holder_of(code, n):
    """The function or class around line [n], by the indentation of formatted code: the first declaration met
    going up and outward."""
    declared, limit = DECLARATION.match(code[n]), len(code[n]) - len(code[n].lstrip())
    for line in reversed(code[:n]):
        if declared:
            break
        indent = len(line) - len(line.lstrip())
        # A line that starts with ")" ends the parameters of the declaration above it.
        if line.strip() and indent < limit and not line.lstrip().startswith(")"):
            declared, limit = DECLARATION.match(line), indent
    return (declared[2] or declared[3]) if declared else None


opened, dialogs = {}, {}
untracked = subprocess.run(["git", "ls-files", "--others", "--exclude-standard"], cwd=ROOT, capture_output=True, text=True, check=True).stdout.split()
for rel in [t for t in tracked + untracked if re.match(r"(shrimpl|template|webapp-runtime)/src/(main|play|standard)/.*\.kt$", t) and (ROOT / t).is_file()]:
    # A comment starts after a space, unlike the "/*" in the text "image/*".
    source = re.sub(r"(?<!\S)/\*.*?\*/", lambda m: "\n" * m.group().count("\n"), (ROOT / rel).read_text(encoding="utf-8"), flags=re.S)
    code = [re.sub(r"(?<!:)//.*", "", line) for line in source.split("\n")]
    for n, line in enumerate(code):
        for match in WINDOW.finditer(line):
            if re.search(r"\b(fun|class)\s+$", line[:match.start()]) or (rel, match.group(1)) in NOT_A_WINDOW:
                continue
            name = match["key"]
            if not name:
                name = holder_of(code, n) or Path(rel).stem
            if name in WINDOW_HELPERS:
                continue
            opened.setdefault((rel, name), n + 1)
            if match["dialog"]:
                dialogs[rel, name] = dialogs.get((rel, name), 0) + 1

named, dialog_rows, header = set(), {}, None
for n, line in enumerate((ROOT / DESIGN).read_text(encoding="utf-8").split("\n"), 1):
    if not line.startswith("|"):
        header = None
        continue
    cells = [c.strip() for c in line.strip("| ").split(" | ")]
    if header is None:
        header = cells
    if header[-1] != "In the code" or header[1] == "Value":
        continue
    for name, file in re.findall(r"`(\w+)` in `([\w/.]+\.kt)`", cells[-1]):
        found = [w for w in opened if w[1] == name and w[0].endswith("/" + file)]
        if not found:
            problem(f"{DESIGN}:{n} names {name} in {file}, which opens no window")
        named.update(found)
        if header[0] == "Dialog":
            for window in found:
                dialog_rows[window] = dialog_rows.get(window, 0) + 1
for window, n in sorted(opened.items()):
    if window not in named:
        problem(f"{window[0]}:{n} opens a window in {window[1]}, which has no row in {DESIGN}")
    elif window[0].startswith("shrimpl/") and dialogs.get(window, 0) > dialog_rows.get(window, 0):
        problem(f"{window[0]}:{n} opens more dialogs in {window[1]} ({dialogs[window]}) than {DESIGN} has rows for them ({dialog_rows.get(window, 0)})")

# 8. With --diff: narration and dates in added document lines (a warning; history belongs in commit messages).
if len(sys.argv) >= 2 and sys.argv[1] == "--diff":
    base = sys.argv[2]
    diff = subprocess.run(["git", "diff", "-U0", base, "--", *expand(DOCS)], cwd=ROOT, capture_output=True,
                          text=True, check=True).stdout
    current = None
    for line in diff.split("\n"):
        if line.startswith("+++ b/"):
            current = line[6:]
        elif line.startswith("+") and not line.startswith("+++"):
            added = line[1:]
            if NARRATION.search(added):
                print(f"check_docs: warning: narration in {current}: {added.strip()}")
            elif current not in DATED_DOCS and DATE.search(added):
                print(f"check_docs: warning: a date in {current} (history belongs in commit messages): {added.strip()}")

if not fail:
    print("check_docs: requirement IDs and paths are in order")
sys.exit(1 if fail else 0)
