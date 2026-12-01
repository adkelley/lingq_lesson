Commit Style Guide (Jeremy Chone–Inspired)

A concise, high-signal commit message format designed for fast scanning in `git log --oneline` while preserving semantic meaning.

---

## Format

```
<symbol> <scope> - <summary>
```

### Components

- **symbol** — denotes the type of change (required)
- **scope** — subsystem, module, or concern (optional but recommended)
- **summary** — short, present-tense description (required)

---

## Symbols

| Symbol | Meaning     | When to Use                                          |
| ------ | ----------- | ---------------------------------------------------- |
| `+`    | Addition    | New feature, capability, or support                  |
| `-`    | Fix         | Bug fix or correction                                |
| `^`    | Improvement | Enhancing existing functionality                     |
| `!`    | Important   | Breaking change, API change, or major behavior shift |
| `>`    | Refactor    | Internal restructuring without changing behavior     |
| `.`    | Minor       | Maintenance, docs, cleanup, version bumps            |

> Note: Older variants may use `*` instead of `>` for refactor.

---
## Examples

```
+ cli - add folder imports
- parser - handle empty article text
^ openai - improve speech error messages
! cli - restrict lesson creation to Japanese
> lingq - extract tokenization polling
. docs - fix typos in README
```

---

## Scope Guidelines

Scopes help localize the change. Keep them short and consistent.

**Common scopes:**

- `cli`
- `parser`
- `lingq`
- `openai`
- `typesafe`
- `docs`
- `config`
- `tests`
- `deps`

**Examples:**

```
+ lingq - add lesson deletion support
- parser - remove leftover image links
^ deps - bump babashka deps
```

---
## Summary Guidelines
Write summaries that are:
- **Concise** — ideally under ~72 characters
- **Present tense** — “add”, not “added”
- **Specific** — describe *what* changed, not just “update”
### Good
```
+ cli - add dry runs for URL imports
```
### Avoid
```
+ stuff - updated things
```
---

## Decision Heuristics

When choosing a symbol:

- Use `+` if something **new exists**
- Use `-` if something **was broken and is now fixed**
- Use `^` if something **got better but already existed**
- Use `!` if the change **affects users or breaks expectations**
- Use `>` if you **restructured code without changing behavior**
- Use `.` if it's **low-impact maintenance**

## Why This Format

This system optimizes for:

- **Scanability** — quickly understand history at a glance
- **Signal over noise** — minimal verbosity, maximum meaning
- **Consistency** — predictable structure across commits

It is intentionally lightweight compared to systems like Conventional Commits, while still conveying semantic meaning.

## Optional

If needed, you can extend the format:

- Multiple scopes:
  `^ cli/lingq - improve upload status messages`

- Breaking-change detail (paired with `!`):
  `! cli - replace article styles with categories`

## Final Check

Before committing:

- [ ] Did I choose the correct symbol?
- [ ] Is the scope accurate and concise?
- [ ] Is the summary clear and in present tense?
- [ ] Would this make sense in `git log --oneline`?
