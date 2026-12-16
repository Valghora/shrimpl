# Phase 5 Audit: Agent Enablement, Instructions and Skills

- Repository: `valghora/shrimpl`, checkout `/home/user/shrimpl`, branch `claude/peaceful-tesla-1e1opo` at `72b0d15` (the `audit-data` head; the source tree is identical to `develop` at `ade3e35`).
- Date: 2026-12-15. Mode: read-only. No repository source or config file was modified. The only file added is this report.
- Module and build context: `audit/2026-12-15/01-ci-build.md` (Phase 1). Findings already raised in Phases 1 to 4 are listed in section 5 and not repeated.
- Side effects of inspection: Gradle wrote only to ignored outputs (`*/build/`, the project cache under `~/.cache/projects/`). The session-start hook (not this audit) refreshed the android/skills mirror under `~/.cache/android-skills` and rewrote the ignored `local.properties`.

## 0. Baseline logs

| Log | State |
|---|---|
| `audit/2026-12-15/verify.log` | Present (316 lines). It covers only the Gradle part of the AGENTS.md "Verify" block: all ten tasks, `BUILD SUCCESSFUL in 4m 44s`, `GRADLE_EXIT=0`. It holds no output from the five script commands of the same block. |
| `gradle-checks.log` | NOT FOUND anywhere in the checkout (`find . -name gradle-checks.log` outside `build/`: no result). Not inspected. |
| `static-analysis.log` | NOT FOUND (same search). Not inspected. |

To cover the script half of the Verify block, this audit ran it itself, cited as **[audit-run]**:

- `./gradlew $GRADLE_FLAGS -q :template:assembleRelease :shrimpl:assembleStandardDebug :shrimpl:assemblePlayDebug`: exit 0, 2m 45s.
- `scripts/check_native_code.sh --none` on the template APK: "no native code", exit 0. `--all-abis` on both Shrimpl debug APKs: "1 native libraries, each for arm64-v8a armeabi-v7a x86_64 x86", exit 0.
- `scripts/check_page_alignment.sh` on all three APKs (not in the Verify block, see Phase 1): "16 KB aligned", exit 0.
- `scripts/check_comments.sh --diff origin/develop`: exit 0, with `fatal: bad revision 'origin/develop'` on stderr (finding F1).
- `scripts/check_docs.py --diff origin/develop`: exit 1, Python traceback `CalledProcessError: Command '['git', 'diff', '-U0', 'origin/develop', ...]' returned non-zero exit status 128` (finding F1).
- `./gradlew :shrimpl:tasks --all` and `:template:tasks --all`: `analyzeStandardReleaseR8Config`, `analyzePlayReleaseR8Config` and `analyzeReleaseR8Config` exist (finding F8).
- `scripts/android_skills.sh list`, `scripts/spec_map.sh` for every requirement ID AGENTS.md cites.

---

## 1. Inventory of agent configuration

### 1.1 Files found

| Category | Files | Notes |
|---|---|---|
| Root instructions | `AGENTS.md` (184 lines, about 1,950 words), `CLAUDE.md` (one line: `@AGENTS.md`) | One source of truth; Claude Code imports it. |
| Claude Code settings and hooks | `.claude/settings.json` (one `SessionStart` hook, nothing else), `.claude/hooks/session-start.sh` | No `permissions`, no `PreToolUse` hooks, no attribution setting. |
| Other agents' setup | `.agents/environment.json` (`{"install": "scripts/setup_agent_env.sh"}`) | The consuming tool is not named anywhere (finding F11). |
| Skills, project-written (3) | `.claude/skills/accessibility/SKILL.md` (44 lines), `.claude/skills/code-comments/SKILL.md` (125), `.claude/skills/android-store-distribution/SKILL.md` (198) plus `references/` (5 files) and `scripts/` (2 Python files) | Not covered by `android_skills.sh check`, by design. |
| Skills, vendored from android/skills (9) | `adaptive`, `android-intent-security`, `android-permissions-security`, `anr-audit-and-fix`, `edge-to-edge`, `jetpack-compose-performance`, `navigation-3`, `r8-analyzer`, `testing-setup` | Each has `LICENSE.txt` and `UPSTREAM.md` with repository, path, commit and dates. |
| Vendored reference (not a skill) | `.claude/references/claude-android-ninja/` (`android-accessibility.md`, `android-accessibility-quick.md`, `LICENSE.md`, `UPSTREAM.md`) | Read through the accessibility skill. |
| Skill governance docs | `docs/SKILLS.md`, `docs/DEVIATIONS.md`, `scripts/android_skills.sh` | |
| Supporting scripts named in instructions | `scripts/setup_agent_env.sh`, `scripts/setup_android_sdk.sh`, `scripts/spec_map.sh`, `scripts/check_comments.sh`, `scripts/check_docs.py`, `scripts/check_native_code.sh`, `scripts/check_page_alignment.sh`, `scripts/check_signing_blocks.sh`, `scripts/release_notes.sh` | All exist and are executable. |

### 1.2 Categories with no files

Searched with `find` (excluding `build/` and `.git/`) for `GEMINI.md`, `.cursor/`, `*.mdc`, `.cursorrules`, `.windsurfrules`, `.clinerules`, `.github/copilot-instructions.md`, `.github/instructions/`, `.github/skills/`, `.github/prompts/` and any `*prompt*` file. **None exist.** `.github/` holds only the four workflows.

High-leverage additions for these categories (none is required; AGENTS.md is the shared source):

- `GEMINI.md` containing only `@AGENTS.md`, mirroring `CLAUDE.md`, if Gemini CLI is ever used: it reads `GEMINI.md` by default unless its context file name setting is changed.
- No `.cursor/rules` or `.github/copilot-instructions.md` is needed while those tools read `AGENTS.md` directly; add a one-line pointer file only if one of them is adopted and turns out not to.
- No `.github/skills/` copy: keep `.claude/skills/` as the only skills tree, as AGENTS.md "What to read" already tells other agents to read `SKILL.md` files by path.

### 1.3 Context loaded on every Claude Code session

| Source | Size |
|---|---|
| `AGENTS.md` via `CLAUDE.md` | about 14 KB, about 1,950 words |
| Skill listing (12 descriptions) | about 4.7 KB of description text; the longest are `adaptive` (834 chars, vendored) and `android-store-distribution` (794 chars, project-written) |
| Session-start hook output | 14 lines, about 3.4 KB today (7 "has an upstream update", 7 "new upstream skill") |

---

## 2. Factual accuracy: what was verified and holds

Every item below was checked against the live tree. Items that failed are findings in section 4.

| Claim (source) | Check | Result |
|---|---|---|
| Docs in "What to read" exist (`AGENTS.md:9-20`) | `test -e` on all 8 docs, `docs/fdroid/README.md`, `CHANGELOG.md`, `fastlane/metadata/android/en-US/changelogs/` | All present |
| Requirement IDs cited in AGENTS.md (R0, R1.1, R1.6, R2.5, R11.4, R11.8, R12.5 to R12.8, R14.7, T1.1) | `scripts/spec_map.sh <ID>` | Each resolves to a spec line (`docs/SHRIMPL_SPEC.md:43,70,144,240,572,606,679,691,709,719,817`, `docs/TEMPLATE_SPEC.md:16`) |
| Rule 2 symbols: `TooltipIconButton`, `ui/common/Notice.kt`, Keyboard Shortcuts Helper, no `ListDetailPaneScaffold`, no `configChanges` in Shrimpl | `grep` | `ui/common/TooltipIconButton` used (`EditScreen.kt:55`); `Notice.kt` exists; `MainActivity.onProvideKeyboardShortcuts` (`shrimpl/.../MainActivity.kt:107`); no `ListDetailPaneScaffold` in Kotlin; `configChanges` only in the template manifest, which DEVIATIONS.md records |
| Rule 3: single `@SuppressLint`, no `@Suppress`, no baselines | `grep -rn` over `*.kt`, `*.xml`, `*.kts` | Only `template/.../MainActivity.kt:544` `@SuppressLint("SetJavaScriptEnabled")` on `applyWebSettings`; no `@Suppress`; no `baseline`, `abortOnError` or `disable` in build files |
| Rule 5 and 6 properties | `gradle.properties:13-16` | `shrimpl.appVersion=1.3.1`, `shrimpl.appVersionCode=131`, `shrimpl.templateVersion=1.1.2` |
| Verify Gradle tasks | `verify.log` | All ten ran; `BUILD SUCCESSFUL`, `GRADLE_EXIT=0` |
| Verify R0 commands, flags and APK paths (`AGENTS.md:101-103`) | [audit-run] | All three pass; flags match `scripts/check_native_code.sh` usage |
| Workflow dispatch commands and `inputs[prerelease]` (`AGENTS.md:128-157`) | `.github/workflows/*.yml` | All four workflows exist; `release.yml:11` declares `prerelease` |
| "testing-setup skill's nine window sizes" (`AGENTS.md:86-87`) | `.claude/skills/testing-setup/SKILL.md:136` | Matches (400/610/900 by 400/500/1000 dp) |
| Accessibility skill: `SwitchItem` sets `toggleableState`, reference link `../../references/claude-android-ninja/android-accessibility-quick.md` | `SettingsItems.kt:242`; `test -e` | Both hold |
| code-comments skill: `check_comments.sh` settings at the top, its fail and warn rules | `scripts/check_comments.sh:1-75` | Match |
| docs/SKILLS.md "Skills in use" matches `.claude/skills/` | `ls` | All 9 vendored and 3 project skills listed; `ui/ShrimplNavigation.kt` exists |
| Vendored skills unchanged | `android_skills.sh check` reported no "differs from upstream at its recorded commit" | Unmodified |
| `.gitignore` ignores r8-analyzer output (`DEVIATIONS.md:75`) | `.gitignore` `/tmp/` | Holds |

---

## 3. Skill quality summary

| Skill | Origin | SKILL.md size | Progressive disclosure | Trigger description | Notes |
|---|---|---|---|---|---|
| accessibility | project | 44 lines | Good: routes to one section of a 49 KB reference through the quick file | Specific, project-scoped | F6 |
| code-comments | project | 125 lines | Self-contained; fine at this size | Broad ("whenever writing, editing or reviewing code") but intended | F10 |
| android-store-distribution | project | 198 lines | Good: 5 references, table at the end says when to read each | Long (794 chars); precise exclusions | F7, F9 |
| adaptive | vendored | 497 lines | Mixed: 22 KB body plus 15 references | Very broad; overlaps navigation-3 and accessibility | F12 |
| android-intent-security / android-permissions-security | vendored | 573 / 621 lines | Weak: 24 KB and 30 KB bodies | Overlap on manifest components, providers, PendingIntents | F12 |
| anr-audit-and-fix | vendored | 35 lines | Good | Specific | |
| edge-to-edge | vendored | 426 lines | No references; all in body | Specific | |
| jetpack-compose-performance | vendored | 193 lines | Good: 9 references | Specific | |
| navigation-3 | vendored | 119 lines | Good: 27 recipe references | Specific | |
| r8-analyzer | vendored | 68 lines | Good | Specific | F8 |
| testing-setup | vendored | 209 lines | Good | Vague ("Analyze and create a testing strategy") | F12 |

Script safety: `android-store-distribution/scripts/check_signing_blocks.py` and `compare_apks.py` only read APKs. `r8-analyzer/scripts/convert_pb_to_json.py` writes only to the path it is given (`tmp/`, ignored). `r8-analyzer` needs `pip install "protobuf>=6.33.4"` (network, unpinned upper bound) and its Path B edits `settings.gradle(.kts)` temporarily, but Path B applies only below AGP 9.3 and this project is on 9.5.3. `scripts/android_skills.sh update` runs `rm -rf` only inside a folder `resolve` found through its `UPSTREAM.md` (`android_skills.sh:53-58,131`), and `add` refuses an existing folder (`:230`). None is destructive outside its own folder.

Vendored skills are never edited (AGENTS.md "Vendored skills"), so findings on them are fixed in project files (`docs/SKILLS.md`, `docs/DEVIATIONS.md`, AGENTS.md), not in the skills.

---

## 4. Findings

- [SEVERITY: Medium] F1. The Verify block's two diff checks break in a fresh clone, one silently and one with a traceback
  - Location: `AGENTS.md:104-105` ("Verify": `scripts/check_comments.sh --diff origin/develop`, `scripts/check_docs.py --diff origin/develop`); `scripts/check_comments.sh:69-72`; `scripts/check_docs.py:247`
  - Evidence: In this cloud checkout `git rev-parse --verify origin/develop` fails ("Needed a single revision"); only the session branch and `audit-data` were fetched. [audit-run] `check_comments.sh --diff origin/develop` prints `fatal: bad revision 'origin/develop'` and exits 0, because the `git diff` sits in a pipeline that ends in `|| true` (`:71-72`), so the narration check is skipped while the run looks green. `check_docs.py --diff origin/develop` exits 1 with a `CalledProcessError` traceback from `subprocess.run([... "git", "diff", ...], check=True)`. CI avoids this by fetching the base first (`.github/workflows/android.yml:74,94`, `git fetch -q --depth=1 origin "$base"`); AGENTS.md says nothing about it.
  - Impact: An agent following Verify literally either gets a false pass on the narration check or a crash it may try to "fix", and rule 3 caps it at three attempts before it stops. Phase 1 and 4 ran these commands successfully only because their checkouts had the ref.
  - Recommendation: Add `git fetch origin develop` as the first line of the Verify block. Make both scripts fail clearly on an unknown base: in `check_comments.sh`, `git rev-parse --verify -q "$base^{commit}" >/dev/null || { echo "check_comments: unknown base $base (git fetch origin develop)"; exit 2; }` before the pipeline; in `check_docs.py`, the same check before `git diff`, printing one line instead of a traceback.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] F2. The no-attribution rule conflicts with the harness's own attribution instructions and has no mechanical guard
  - Location: `AGENTS.md:118-123` ("Commit identity": "Never add a `Co-Authored-By: Claude` or `Claude-Session:` trailer ... or a 'Generated with Claude Code' line"); `.claude/settings.json` (no attribution setting); `scripts/setup_agent_env.sh:16-17` (sets identity, no commit-msg hook)
  - Evidence: In this very session the Claude Code cloud harness injected a system reminder telling the agent to end every commit with `Co-Authored-By: Claude ...` and `Claude-Session: https://claude.ai/code/session_...`, and PR bodies with "Generated with Claude Code". The reminder itself says user instructions take precedence, so a careful agent obeys AGENTS.md, but the repository relies on that precedence alone: nothing in `.claude/settings.json` turns attribution off, and no git hook rejects the trailers.
  - Impact: The rule is the owner's non-negotiable (commits are the owner's). Two instruction sources disagreeing on every commit is exactly where an agent slips, and a slipped trailer is in pushed history, which AGENTS.md forbids rewriting ("Never force-push").
  - Recommendation: Turn it off at the source in `.claude/settings.json` with Claude Code's attribution setting (empty commit and PR attribution; check the current settings reference for the key name, as it has changed between versions). For every agent, add a tracked `.githooks/commit-msg` that rejects `^Co-Authored-By: .*Claude` and `^Claude-Session:` lines, and have `scripts/setup_agent_env.sh` run `git config core.hooksPath .githooks` next to the identity lines.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] F3. Irreversible git rules are prose only: no deny list for force-push, pushes to main, or tags
  - Location: `AGENTS.md:115-117` ("Never commit to, merge into or tag `main` ... Never force-push"), `AGENTS.md:156` ("Nobody pushes tags"); `.claude/settings.json` (only `hooks.SessionStart`)
  - Evidence: `.claude/settings.json` has no `permissions` block and no `PreToolUse` hook. Nothing blocks `git push --force`, `git push origin main`, `git push --tags`, `git tag`, or a `gh api .../merges` call against `main`. AGENTS.md is the only barrier.
  - Impact: These are the actions that cannot be undone by the next commit; a mistaken push to `main` would bypass the release gates (Android, Emulator, F-Droid green) that AGENTS.md "A merge to main" builds around. GitHub branch protection may catch some of it (Phase 1 did not query it), but not tags or force-pushes to work branches.
  - Recommendation: Add to `.claude/settings.json` a `permissions.deny` list: `Bash(git push --force:*)`, `Bash(git push -f:*)`, `Bash(git push origin main:*)`, `Bash(git push --tags:*)`, `Bash(git tag:*)`, `Bash(git checkout main:*)` (adjust to the current matcher syntax). For agents other than Claude, a tracked `.githooks/pre-push` that refuses `refs/heads/main` and `refs/tags/*` covers the same, installed by the same `core.hooksPath` line as F2.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] F4. Three non-negotiables have no automated check: suppressions, version bumps, and the `:core` boundary for new dependencies
  - Location: `AGENTS.md:47-50` (rule 3), `:53-62` (rules 5 and 6); `scripts/check_comments.sh`, `scripts/check_docs.py`, `.github/workflows/android.yml` (no such step)
  - Evidence: `grep -rn "Suppress\|templateVersion\|appVersion" scripts .github/workflows` returns nothing. Lint cannot flag a Kotlin `@Suppress`. No script compares a branch's changes under `template/src` with a raise of `shrimpl.templateVersion` (and `shrimpl.appVersion`) against the base, though the rule is mechanical ("a template change raises both"). Rule 4's import ban is largely enforced by `:core` being `kotlin("jvm")`, but a new `implementation` of an Android artifact in `core/build.gradle.kts` is not checked.
  - Impact: These rules depend on agent memory across long sessions. A missed template version bump means installed web apps are never offered the Update (R11.4); a stray `@Suppress` quietly lowers the lint bar the project calls "non-negotiable".
  - Recommendation: Add one script (for example `scripts/check_rules.sh --diff <base>`) run in the Checks job and in Verify: fail on `@Suppress(` or `@file:Suppress` in `*.kt`, on any `@SuppressLint` other than the recorded one, on `lintOptions`/`lint { baseline` in build files, and, when `git diff --name-only <base>` touches `template/src/` or `template/build.gradle.kts`, on `shrimpl.templateVersion` and `shrimpl.appVersion` both unchanged from the base.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] F5. The skill-update gate blocks every session while 14 items wait, and adds 3.4 KB of context each time
  - Location: `AGENTS.md:170-177` ("Vendored skills": "ask the owner, before other work"); `.claude/hooks/session-start.sh:11-13`; `docs/SKILLS.md:15-20,64-98`
  - Evidence: The hook printed 7 "has an upstream update" notes (adaptive, android-intent-security, android-permissions-security, jetpack-compose-performance, navigation-3, r8-analyzer, testing-setup; upstream dated 2026-12-01 to 2026-12-11, ours 2026-11-10 to 2026-11-14) and 7 "new upstream skill" notes (`device-ai/ml-kit-genai-decision`, `device-ai/ml-kit-genai-embedding`, `identity/digital-credentials/credential-holder`, `credential-issuer`, `credential-verifier`, `phone-number-verification`, `security/android-jni-security`). Phase 1 (`01-ci-build.md:290`) recorded the same 7 and 7 earlier today, so the backlog persists across sessions. The "before other work" rule has no exception for an explicit task, a scheduled or unattended session, or a read-only audit like this one. The hook also discards stderr (`2>/dev/null`), so when `check` exits 2 partway (one upstream unreachable) the notes already printed appear with no sign the check was incomplete.
  - Impact: Every session either stalls on a question before its real task or ignores a written rule; unattended sessions can only do the latter. The repeated notes cost context in every session.
  - Recommendation: (1) Clear the "new skill" half now: add the 7 paths to `docs/SKILLS.md` "Not adopted" (the device-ai ones: "No on-device AI features"; the identity ones: "Shrimpl has no accounts", as the existing identity rows; `security/android-jni-security`: "No native code of our own (R0)"). (2) Reword the rule to "raise it with the owner at the start, then carry on with the task unless they say otherwise". (3) In `android_skills.sh check`, print one summary line ("7 skill updates, 0 new; run scripts/android_skills.sh check for details") when stdout is not a terminal, and pass a "check incomplete" line through on exit 2.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] F6. A deviation that waives the testing-setup and adaptive skills' screenshot tests rests on an AGP version the project no longer uses
  - Location: `docs/DEVIATIONS.md:37` (testing-setup, "Steps 3 and 8, and the adaptive skill's step 1: screenshot tests")
  - Evidence: The "Why" column reads "Test suites need AGP 9.5.0-alpha03 or later (this project uses stable 9.4.1) ... Revisit when AGP 9.5 is stable." `gradle/libs.versions.toml:2` is `agp = "9.5.3"` (stable), so the revisit condition has been met and the stated premise is false. Phase 4 spot-checked DEVIATIONS.md and did not reach this row.
  - Impact: `docs/SKILLS.md:9-11` tells agents a skill is followed as written unless DEVIATIONS.md says otherwise. Agents will keep skipping the adaptive skill's step 1 and testing-setup's steps 3 and 8 on a reason that no longer holds; the remaining reasons in the row (owner judges looks; reference images need a desktop) may still justify it, but nobody has re-decided.
  - Recommendation: Re-decide with the owner. Either adopt Compose Preview Screenshot Testing now that AGP 9.5 is stable, or rewrite the row's "Why" without the AGP clause and drop "Revisit when AGP 9.5 is stable".
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] F7. The store-distribution skill's `scripts/...` paths are skill-relative and collide with the repository's `scripts/`, where a second, different implementation lives
  - Location: `.claude/skills/android-store-distribution/SKILL.md:102,107,184,187`; `.claude/skills/android-store-distribution/scripts/check_signing_blocks.py`; `scripts/check_signing_blocks.sh`
  - Evidence: The skill tells the reader to run `scripts/check_signing_blocks.py` and `scripts/compare_apks.py`. From the repository root, where every other command in AGENTS.md runs, those paths do not exist; the repository has `scripts/check_signing_blocks.sh` instead. The two checkers differ: the skill's `ALLOWED` includes `0x6DFF800D` ("source stamp"), the repository's (`scripts/check_signing_blocks.sh`, inline Python `ALLOWED`) does not. r8-analyzer avoids the ambiguity with an explicit `<skill_dir>` placeholder (`r8-analyzer/SKILL.md:34-36`).
  - Impact: An agent following the skill gets "No such file", or runs the repository script believing it is the one the skill describes. Two allow-lists for the same release gate can disagree on an APK.
  - Recommendation: In the skill (project-owned, so editable), write the paths as `<skill_dir>/scripts/...` with one sentence defining `<skill_dir>`. Make `scripts/check_signing_blocks.sh` call the skill's Python file, or record in `docs/BUILD_NOTES.md` why the repository gate is stricter (no source stamp).
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] F8. r8-analyzer's commands and R8-pin lookup do not match this project, and docs/SKILLS.md does not translate them
  - Location: `.claude/skills/r8-analyzer/SKILL.md:32-33,45`; `docs/SKILLS.md:41`; `build.gradle.kts:1-10`
  - Evidence: The skill looks for an R8 pin in `settings.gradle(.kts)` and uses `:app:analyzeReleaseR8Config` as its example. Shrimpl pins R8 9.6.1 on the root `buildscript` classpath (`build.gradle.kts:3-10`; `settings.gradle.kts` has none), and the tasks are `:shrimpl:analyzeStandardReleaseR8Config`, `:shrimpl:analyzePlayReleaseR8Config` and `:template:analyzeReleaseR8Config` ([audit-run] `tasks --all`). The SKILLS.md row names neither.
  - Impact: An agent may report AGP's bundled R8 version instead of the pinned one, and wastes a Gradle run on a task that does not exist.
  - Recommendation: Extend the `docs/SKILLS.md` r8-analyzer row: "R8 is pinned in the root `build.gradle.kts` buildscript, not settings; tasks: `:template:analyzeReleaseR8Config` (copied into every web app, analyze first), `:shrimpl:analyzeStandardReleaseR8Config`."
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] F9. AGENTS.md carries release-only procedure, UI wording rules and duplicated rules in every session's context
  - Location: `AGENTS.md:69-83` ("Text and color", about 170 words), `:135-157` ("A merge to main", about 285 words), `:56-62` (rule 6), `:170-177` ("Vendored skills", about 130 words); `.claude/skills/android-store-distribution/SKILL.md:3` (794-character description)
  - Evidence: Rule 6 restates `docs/SHRIMPL_SPEC.md:606-622` (R11.8) and the comment at `gradle.properties:8-11`: three copies of one rule. "A merge to main" restates R12.5 and R12.6 (`docs/SHRIMPL_SPEC.md:679-708`) step by step. "Vendored skills" restates `docs/SKILLS.md:13-28`. "Text and color" applies only to UI text but is loaded for build, CI and `:core` work too. The store-distribution description is the second-longest in the skill listing that every session loads.
  - Impact: About 600 of AGENTS.md's 1,950 words are needed only for releases or UI text, and each duplicate is another place to update (F6 shows how a copy drifts).
  - Recommendation: Move the four release steps to a `docs/RELEASING.md` (or into the store-distribution skill's workflow C) and leave in AGENTS.md the hard rules plus a pointer ("A merge to main is a release, only when the owner says so; follow docs/RELEASING.md"). Move "Text and color" into the accessibility skill's "Project rules" or a short project `ui-text` skill, keeping one line in AGENTS.md. Shorten rule 6 to the agent-facing deltas (one bump per branch, both versions for a template change, ask past x.9.9) and cite R11.8. Cut the store-distribution description to the "Use it when" and "Don't use it" clauses.
  - Scope Tag: `refactor`

- [SEVERITY: Low] F10. Small instruction mismatches: the change log section and the narration check
  - Location: `AGENTS.md:178-182` ("Change log"); `CHANGELOG.md:1-3`; `.claude/skills/code-comments/SKILL.md:98`; `scripts/check_comments.sh:5-6`
  - Evidence: AGENTS.md says a user-visible change "adds a plain-words line under `## Unreleased`", but `CHANGELOG.md` currently starts with `## 1.3.1` and has no Unreleased section; nothing says to create it or where. The code-comments edit routine says "run `scripts/check_comments.sh`" before committing, without `--diff`, while the narration warning the same routine asks the agent to look for runs only with `--diff <base>`.
  - Impact: Minor: an agent may append to the 1.3.1 section (already released) or skip the narration check the skill relies on.
  - Recommendation: AGENTS.md: "under `## Unreleased` (add it above the newest version if missing)". code-comments step 3: "run `scripts/check_comments.sh --diff origin/develop`".
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] F11. `.agents/environment.json` has no named consumer
  - Location: `.agents/environment.json`; `AGENTS.md:20` ("`.agents/environment.json` points cloud agents to it")
  - Evidence: The file is `{"install": "scripts/setup_agent_env.sh"}`. No document says which agent or service reads `.agents/environment.json` or this schema; Claude Code uses the hook instead.
  - Impact: If no tool reads it, it is dead configuration that the next maintainer must keep in step with the script; if one does, a schema change there breaks setup silently.
  - Recommendation: Name the consumer and link its documentation in the AGENTS.md row (or in `docs/BUILD_NOTES.md`), or delete the file.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] F12. Overlapping skill triggers with no precedence, and a vague testing-setup trigger
  - Location: `docs/SKILLS.md:32-42`; skill descriptions of `adaptive`, `navigation-3`, `accessibility`, `android-intent-security`, `android-permissions-security`, `testing-setup`
  - Evidence: `adaptive` (Step 3, multi-pane with Navigation 3 scenes) and `navigation-3` (scenes, list-detail) both claim pane work and ship the same reference file (`material-listdetail.md`, byte-identical in both). `adaptive` (tooltips, keyboard shortcuts, touch targets) and `accessibility` (touch targets, keyboard) overlap. The two security skills both cover exported components, providers and PendingIntents. `testing-setup`'s description ("Analyze and create a testing strategy ...") does not match "add a test for X", so it rarely auto-triggers; AGENTS.md "What to read" points tests to `docs/TESTING.md` only.
  - Impact: Several 20 to 30 KB skills can load for one change, and an agent has no rule for which wins where they disagree. The testing skill is missed on routine test work.
  - Recommendation: Add a "Where skills overlap" paragraph to `docs/SKILLS.md`: navigation-3 owns back stack and scene wiring, adaptive owns breakpoints and pane rules, accessibility owns semantics and contrast; for security, intent-security for incoming intents and links, permissions-security for manifest permissions and provider access. Add the testing-setup skill to the "write or change tests" row of AGENTS.md "What to read".
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] F13. The accessibility skill's Testing section omits the emulator test that does run the accessibility checks
  - Location: `.claude/skills/accessibility/SKILL.md:37-44`; `docs/DEVIATIONS.md:91`; `shrimpl/src/androidTest/java/com/valghora/shrimpl/AccessibilityChecksTest.kt`
  - Evidence: The skill says Google's Accessibility Test Framework checks "don't run under Robolectric" and Espresso checks "need a device", and stops there. DEVIATIONS.md records that ATF runs on the emulator in `AccessibilityChecksTest` (with a negative control), and the file exists.
  - Impact: An agent adding a screen will add Robolectric semantics tests but not extend the one test that applies ATF, so a new screen can go unchecked by it.
  - Recommendation: Add one bullet: "A new screen or dialog gets a case in `AccessibilityChecksTest` (androidTest, runs in the Emulator workflow)."
  - Scope Tag: `safe-local-fix`

---

## 5. Already reported in earlier phases (not repeated)

| Phase finding | Agent-enablement relevance |
|---|---|
| Phase 1: AGENTS.md Verify omits `scripts/check_page_alignment.sh` (`01-ci-build.md:263-268`) | [audit-run] confirms the check passes today on all three APKs; the gap remains |
| Phase 1: `docs/BUILD_NOTES.md` lint warning count is stale | Agents read BUILD_NOTES before build work (AGENTS.md "What to read") |
| Phase 4 A1: the webkit `Invariant:` marker is not true for `postMessage` | AGENTS.md rule 7 states the same invariant |
| Phase 4 B3: `setup_agent_env.sh` sets the git identity without saying so | Overlaps F2's recommendation to extend that script |
| Phase 4 B6: `docs/SKILLS.md` rejects Play skills as "not on Play" | Same table F5 asks to extend |

## 6. Checked with no finding

- `CLAUDE.md` is a single `@AGENTS.md` import: one source for Claude Code, no duplicated root instructions.
- All 9 vendored skills match their recorded upstream commit (no "differs from upstream" note); each carries `LICENSE.txt` and an `UPSTREAM.md`. The reference's `LICENSE.md` is present.
- AGENTS.md's routing table ("What to read") covers spec, UI, sizes, stores, deviations, tests, build, distribution, skills and setup, each pointing at an existing file.
- `docs/DEVIATIONS.md` has a section for each vendored skill with a recorded departure, and the reference's unresolved links (`INDEX-sections.md`, `android-i18n.md`) are documented both there and in the accessibility skill.
- `scripts/spec_map.sh` and `scripts/check_comments.sh` are deterministic, read-only and fast; every ID AGENTS.md cites resolves.
- The session-start hook is best-effort (`timeout 30`, failures quiet) and runs `setup_agent_env.sh` only when `CLAUDE_CODE_REMOTE=true`.

## 7. Not inspected

- Bodies of the vendored reference files under `.claude/skills/*/references/` beyond file lists, sizes and duplicate checks.
- Whether any other tool actually reads `.agents/environment.json` (F11).
- GitHub branch protection and rulesets (F3 relies on repository files only).
- The upstream diffs behind the 7 skill updates: under AGENTS.md "Vendored skills" that review is the owner's decision.

## 8. Findings index

| # | Severity | Title | Scope |
|---|---|---|---|
| F1 | Medium | Verify's diff checks break without a local `origin/develop` | safe-local-fix |
| F2 | Medium | No-attribution rule conflicts with the harness and has no guard | safe-local-fix |
| F3 | Medium | Force-push, push to main and tags are prose-only rules | safe-local-fix |
| F4 | Medium | No check for suppressions, version bumps or `:core` dependencies | safe-local-fix |
| F5 | Medium | Skill-update gate blocks every session; 14 items pending | safe-local-fix |
| F6 | Medium | Screenshot-test deviation cites AGP 9.4.1; project is on 9.5.3 | safe-local-fix |
| F7 | Low | Store-distribution skill's script paths collide with repo `scripts/` | safe-local-fix |
| F8 | Low | r8-analyzer task names and R8 pin location not mapped | safe-local-fix |
| F9 | Low | AGENTS.md carries release and UI text rules in every session | refactor |
| F10 | Low | Change log section and narration check mismatches | safe-local-fix |
| F11 | Low | `.agents/environment.json` has no named consumer | safe-local-fix |
| F12 | Low | Overlapping skill triggers, vague testing-setup trigger | safe-local-fix |
| F13 | Low | Accessibility skill omits `AccessibilityChecksTest` | safe-local-fix |
