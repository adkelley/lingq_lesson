# AGENTS.md

## Project
LingQ Lesson is a Clojure/Babashka CLI that creates private Japanese lessons in
LingQ from article URLs or local folders. URL imports use Defuddle to extract
readable text and article metadata and download a cover image. Folder imports
read a local transcript and optional cover image; with `--generate-image`, they
generate a missing cover with OpenAI and save it in the folder. Both classify the
article's category and estimate JLPT difficulty with OpenAI or TypeSafe, generate
Japanese descriptions with OpenAI and text-to-speech audio with Azure Speech, and
import the lesson into LingQ. Users can choose a course and classifier and override category, voice,
difficulty, and description. The CLI also lists, merges, patches, and deletes
courses and lessons. See README.md for usage and the JLPT-to-LingQ level mapping.

## Run
- Install Babashka and the Clojure CLI; `bb lint` also requires `clj-kondo`.
- For URL imports, install Node.js and run `npm install` for Defuddle.
- Create and upload a lesson from an article: `bb lingq url <article-url>`
- Create and upload a lesson from a folder: `bb lingq folder <folder-path>`
- List courses: `bb lingq courses ja`
- Inspect options: `bb lingq url --help`
- Start a REPL with `clojure` or `clojure -M:rebel`, or an nREPL server with `clojure -M:nrepl`.

## Code Layout
All source files are under `src/lingq_lesson/`.
- `core.clj`: CLI entrypoint and command dispatch.
- `url_cmd.clj` and `folder_cmd.clj`: import options and lesson orchestration.
- `courses_cmd.clj`, `lessons_cmd.clj`, `merge_cmd.clj`, `patch_cmd.clj`, and `delete_cmd.clj`: course and lesson management commands.
- `lesson.clj`: voice selection and audio creation.
- `lesson_options.clj`: shared option values, categories, difficulty mapping, and course selection.
- `parser.clj`: Defuddle integration, text cleanup, metadata, and image downloads.
- `openai/`: article, category, and JLPT classification, description generation, and cover image generation.
- `azure/`: text-to-speech client and voices.
- `typesafe/`: alternative article, category, and JLPT classification.
- `audio.clj`: PCM joining and MP3 encoding with FFmpeg.
- `narration.clj`: text preparation and chunking for narration.
- `api.clj`: shared JSON, request header, and error handling helpers.
- `openai.clj`, `typesafe.clj`, and `azure.clj`: provider endpoints, API keys, and error messages.
- `lingq.clj`: LingQ API client, lesson import, retry handling, tokenization polling, and audio attachment.
- `test/lingq_lesson/`: regression tests; `scripts/test_runner.clj`: Babashka test runner.

## Build Commands
- Run all tests: `bb test`
- Run one test namespace: `bb -e "(require 'clojure.test 'lingq-lesson.parser-test) (clojure.test/run-tests 'lingq-lesson.parser-test)"`
- Run one test var (prints nothing on success): `bb -e "(require 'clojure.test 'lingq-lesson.parser-test) (clojure.test/test-vars [#'lingq-lesson.parser-test/parse-defuddle-json-keywordizes-article-data])"`
- Check formatting: `clojure -M:fmt check src test scripts`
- Format specific files: `clojure -M:fmt fix <file>...`
- Format all of `src`, `test`, and `scripts`: `bb fmt`
- Run linter: `bb lint`

## LLM Code Style Preferences
@LLM_CODE_STYLE.md

Read `LLM_CODE_STYLE.md` before writing or reviewing code.

## Environment
- Lesson creation requires `OPENAI_API_KEY`, `LINGQ_API_KEY`, `AZURE_SPEECH_KEY`, and `AZURE_SPEECH_REGION`; the TypeSafe classifier also requires `TYPESAFE_API_KEY`.
- Course and lesson management commands require `LINGQ_API_KEY`.
- Dry runs need no LingQ key, only the selected classifier's key, and no key if both category and JLPT level are supplied.
- Never print, log, or commit API keys
- If exception data includes headers, `authorization` and `ocp-apim-subscription-key` must be redacted

## Dependencies
- HTTP client: `hato`
- JSON: `cheshire`
- CLI parsing: `babashka.cli`
- Filesystem operations: `babashka.fs`
- Shell commands: `babashka.process`
- Audio joining and MP3 encoding: `ffmpeg`, which must be on the PATH
- Article extraction: Node's `defuddle` CLI, invoked through `npx`

## Editing Guidance
- The user is the primary coder. By default, the agent guides, plans, explains, and reviews rather than implementing changes.
- Help the user develop idiomatic Clojure: explain design tradeoffs, encourage small functions and clear data flow, and review correctness, validation, concurrency, and appropriate tests.
- Offer focused examples and incremental next steps so the user can write and understand the code. Make code changes only when the user explicitly requests implementation; direct requests to update documentation authorize those documentation edits.
- Keep this repo simple and educational.
- Prefer small functions with clear names
- Keep CLI orchestration separate from article parsing and API clients.
- Coerce and validate CLI options at the boundary; preserve automatic behavior when overrides are absent.
- LingQ tokenizes imports asynchronously: wait for the lesson lock to clear before attaching audio.
- Mock external services in tests; avoid paid API calls or real LingQ uploads during routine verification.
- Do not replace working code with large abstractions unless requested.

## Commits
@COMMIT.md

Read `COMMIT.md` before committing.

## Verification
- While working, run the focused tests for the code you are changing.
- Before finishing a code change, run all tests, the linter, and the formatting check (CI runs the tests and formatting check).
- Format only the files you changed.
- For CLI changes, check `bb lingq <command> --help` and add focused parsing/behavior tests with mocked services.
