# LingQ Lesson

Create a private Japanese LingQ lesson from an article URL or a local transcript folder.

For URL imports, the app fetches article content with Defuddle, extracts readable lesson text,
downloads the article image, classifies its subject category and estimates JLPT
reading difficulty with TypeSafe or OpenAI, maps that estimate to a LingQ lesson
level, generates Azure text-to-speech audio, and posts a private Japanese lesson
to LingQ with timestamps that synchronize the text and audio.

## Language support

Lesson creation and course listing currently support Japanese only. Lessons are
imported into LingQ using `ja`, and difficulty is estimated with the Japanese
JLPT rubric. French and other languages are not supported; a manual level
override does not change the lesson language.

For URL imports, before downloading the cover or calling a classifier, the app checks Defuddle's
language metadata. Explicit non-Japanese language tags are rejected, including
in dry runs. Japanese tags such as `ja` and `ja-JP` are accepted. Missing or blank
metadata is allowed: this is a metadata guard, not automatic language detection,
so use Japanese articles even when the source does not declare its language.

## Usage

List your Japanese LingQ courses (`ja` is the default and only supported language):

```sh
bb lingq courses ja
```

The command prints each course's ID and title. Use the ID when selecting a
course for a lesson upload.

List lessons in a Japanese course:

```sh
bb lingq lessons 2948600
```

The course ID is required and must be a positive integer. The command requires
`LINGQ_API_KEY` and prints lesson IDs, titles, and source URLs in columns.
Titles are truncated with an ellipsis and padded to 30 terminal columns,
counting ordinary Japanese and full-width characters as two columns. This only
changes the display; lesson titles in LingQ remain unchanged. Missing source
URLs are shown as blank, and an empty result prints `No lessons found.`

The command follows LingQ's pagination links until all pages have been fetched,
then displays the combined lesson list.

URL and folder imports automatically select a Japanese course using the effective article
category, including any `--category` override. Course titles are matched without
regard to capitalization: `culture` matches `Culture`. The compound categories
`science-technology` and `education-careers` match `Science & Technology` and
`Education & Careers`, respectively.

If the category has no matching course, or more than one matching course, the
command uses `Quick Imports` (also matched without regard to capitalization).
If that fallback is missing or ambiguous, the command stops before generating
audio or uploading. Collection lookup errors also stop the import.

The optional `--course-id` flag overrides automatic selection and skips collection
lookup:

```sh
bb lingq url https://example.com/article --course-id 123456
```

Example output:

```text
ID           Title
------------------------------------------------------------
123456       Japanese Politics
234567       Japanese News
```

Create a lesson from an article URL:

```sh
bb lingq url https://example.com/article
```

### Import from a folder

Put one nonblank UTF-8 Japanese transcript (`.md` or `.txt`) directly in the
folder. Its filename supplies the lesson title, so `湖の朝.md` becomes `湖の朝`.
Use text that is ready to read aloud. Narration starts with the title, then a
blank line, then the transcript with its paragraph breaks intact.

You can include one cover image (`.jpg`, `.jpeg`, or `.png`). Extensions are
case-insensitive. Without an image, LingQ supplies the cover unless you pass
`--generate-image`.

```text
morning-walk/
  湖の朝.md
  cover.jpg
```

Preview the title, category, and difficulty before uploading. This example
supplies both assessment values, so it runs locally and skips classification.

```sh
bb lingq folder ./morning-walk --dry-run --category culture --jlpt-level n3
```

To create the lesson with automatic assessment and a description of your choice, run

```sh
bb lingq folder ./morning-walk --description "朝の湖を歩いた記録。"
```

Folder imports generate a Japanese description from the transcript unless you supply one. Descriptions are limited to 200 characters. URL imports keep an existing article description within that limit and generate one when it is missing or too long. Dry runs skip generation. Folder imports also accept `--classifier`,
`--course-id`, and `--voice`. Run `bb lingq folder --help` for the full list.

To generate a cover image for a folder that has none, run

```sh
bb lingq folder ./morning-walk --generate-image
```

The app sends the first 4,000 characters of the transcript to OpenAI and requests
a 1024x1024 PNG with `gpt-image-2.6-flare` at medium quality. It saves the image
in the folder as `<title>.png` (for example, `湖の朝.png`) and uses it as the
lesson cover. Later imports of the same folder reuse the saved file; delete it to
generate a new one. If the folder already has a cover image, that image is used
and nothing is generated. Dry runs never generate images. Image generation is a
paid OpenAI request and is available only for folder imports.

### Manage courses and lessons

Merge two Japanese courses by moving all lessons from the first course into the
second:

```sh
bb lingq merge 123456 2948600
```

Both positional course IDs are required and must be positive integers. The first
is the source; the second is the destination. The command requires
`LINGQ_API_KEY`, fetches all pages of source lessons, and moves each lesson in
turn. The source course remains in place after its lessons have been moved.
An empty source prints `No lessons to merge.` If a move fails, the command stops;
lessons already moved remain in the destination.

Request deletion of an existing Japanese course:

```sh
bb lingq delete course 2942688
```

The course ID is required and must be a positive integer. The command requires
`LINGQ_API_KEY` and prints `Deletion accepted for course <id>.` after a successful
response. HTTP 202 indicates acceptance, not confirmed completion. The effect
on lessons inside a nonempty course has not been verified. Course deletion
remains separate from `merge`, which leaves the source course in place.

Request deletion of an existing Japanese lesson:

```sh
bb lingq delete lesson 47139983
```

The lesson ID is required and must be a positive integer. The command requires
`LINGQ_API_KEY` and prints `Deletion accepted for lesson <id>.` after a
successful response. HTTP 204 indicates that the lesson was deleted
successfully. Lesson deletion removes the lesson but does not delete the course.

Move an existing Japanese lesson to another course:

```sh
bb lingq patch lesson 47139983 --course-id 2948600
```

Rename an existing Japanese lesson:

```sh
bb lingq patch lesson 47139983 --title "New lesson title"
```

Move and rename a lesson in the same request:

```sh
bb lingq patch lesson 47139983 --course-id 2948600 --title "New lesson title"
```

The positional lesson ID is required and must be a positive integer. Supply at
least one of `--course-id` (the destination course ID, also a positive integer)
or `--title`. The command requires `LINGQ_API_KEY` and prints the lesson ID and
updated API field names after the update succeeds. A course move is reported
as `:collection`; a title change is reported as `:title`.

Rename an existing Japanese course:

```sh
bb lingq patch course 2948600 --title "New course title"
```

The positional course ID is required and must be a positive integer. The
`--title` option is currently required. The command requires `LINGQ_API_KEY`
and prints the course ID and updated API field names after the update succeeds.

Use `patch lesson <lesson-id>` for lesson updates and `patch course <course-id>`
for course updates.

The `url` command takes the article URL as its required positional argument:

```sh
bb lingq url https://example.com/article --classifier openai --category science-technology
bb lingq url https://example.com/article --dry-run --classifier typesafe
```

`--classifier` selects `typesafe` or `openai` (the default). Both assess article
category and Japanese reading difficulty. `--category` overrides the selected
category, and `--jlpt-level` sets the difficulty. Supplying both skips the
classification request for URL and folder imports.

Dry runs print title, category, and difficulty without downloading the cover,
looking up courses, generating audio, or uploading to LingQ.

Categories follow [Yomiuri's Shinbun's](https://www.yomiuri.co.jp) broad subject sections:

Category | Subject | Default voice
--- | --- | ---
`society` | Crime, courts, accidents, social issues | `nanami`
`politics` | Government, elections, policy | `masaru`
`business` | Economy, companies, markets | `masaru`
`sports` | Athletic competition | `masaru`
`international` | Foreign affairs and overseas developments | `nanami`
`regional` | Local communities and regional affairs | `nanami`
`science-technology` | Science, space, IT, engineering | `nanami`
`culture` | Entertainment, arts, books, heritage | `nanami`
`lifestyle` | Food, travel, relationships, everyday living | `nanami`
`education-careers` | Education, admissions, job hunting | `nanami`
`health` | Medicine, healthcare, wellbeing | `nanami`
`weather` | Weather and forecasts | `nanami`
`other` | Content outside these categories | `nanami`

Classification prefers a specific subject over geography when the subject is
central. Categories determine the destination course and default voice.
Use `--voice` to override the voice (`masaru` or `nanami`).
The former article `--style` / `--vibe` options are replaced by `--category`.

Other options include `--image <url>` for the cover and `--course-id <id>`
for the destination course. The article URL is required; both it and any
`--image` URL are validated as HTTP or HTTPS URLs at the CLI boundary.

Print general or command-specific help:

```sh
bb lingq --help
bb lingq url --help
bb lingq folder --help
bb lingq delete --help
bb lingq delete course --help
bb lingq delete lesson --help
bb lingq merge --help
bb lingq patch --help
bb lingq patch lesson --help
bb lingq patch course --help
bb lingq lessons --help
```

## Requirements

Install Babashka, the Clojure CLI, and FFmpeg, which joins and encodes the lesson
audio (`brew install ffmpeg` on macOS). For URL imports, also install Node.js
and the Defuddle dependency:

```sh
npm install
```

URL imports invoke Defuddle through `npx`. Folder imports read local files directly.

Set API keys in the environment:

```sh
export OPENAI_API_KEY=...
export LINGQ_API_KEY=...
export TYPESAFE_API_KEY=...
export AZURE_SPEECH_KEY=...
export AZURE_SPEECH_REGION=westus2
```

Dry runs do not require `LINGQ_API_KEY`. TypeSafe classification requires
`TYPESAFE_API_KEY`; OpenAI classification, generated descriptions, and image
generation require `OPENAI_API_KEY`. Audio generation requires `AZURE_SPEECH_KEY`
and `AZURE_SPEECH_REGION`, the key and region of an Azure Speech resource.

## What It Does

```text
URL via Defuddle or local folder via transcript reader
  |
  v
canonical article map
  |
  v
TypeSafe or OpenAI category + JLPT assessment
  |
  v
Apply category and difficulty overrides
  |
  v
Resolve course from category or explicit course ID (skipped for dry runs)
  |
  v
OpenAI cover image (folder imports with --generate-image and no cover)
  |
  v
Azure text-to-speech (skipped for dry runs)
  |
  v
LingQ lesson import
  |
  v
LingQ audio attachment
  |
  v
LingQ timestamp generation
```

The created lesson includes:

- title
- cleaned article text
- cover image when supplied or generated
- Azure-generated audio. Hiragana readings after kanji, such as 鞭（むち）, stay in
  the lesson text but are left out of the narration so they aren't read twice
- timestamps that synchronize lesson text with the audio
- description when supplied
- source-derived tags and original URL when available
- estimated or explicitly selected LingQ level

LingQ tokenizes imported lessons asynchronously, so the app waits for the lesson
lock to clear before attaching audio. Once audio processing finishes, the app
asks LingQ to generate timestamps and waits for timestamp generation to finish.

## Difficulty Estimation

The selected classifier evaluates the cleaned article text with two choice
questions: subject category and Japanese reading difficulty. TypeSafe uses
`jev-1.16.0` through its System One API; OpenAI uses `gpt-6-luna` through its
Decisions API. Both use equivalent instructions and descriptions for each
category and JLPT level.

The difficulty rubric considers vocabulary, grammar, kanji, sentence complexity,
and required domain knowledge. The application selects the returned choice and
maps it to a LingQ level; it does not generate a written justification.

The module maps JLPT levels to LingQ levels before import:

```text
N5 -> 1
N4 -> 2
N3 -> 3
N2 -> 4
N1 -> 5
Above N1 -> 6
```

Use `--jlpt-level` with `N5`, `N4`, `N3`, `N2`, `N1`, or `above-n1`.
Dry runs display the effective category, JLPT level and corresponding LingQ
level. Model estimates are approximate and can differ between providers.

## Tasks

List available tasks:

```sh
bb tasks
```

Run the app:

```sh
bb lingq url https://example.com/article
```

Run tests:

```sh
bb test
```

Tests mock external services, including CLI classifier selection, its OpenAI
default, invalid classifier rejection, category/voice overrides, and difficulty
overrides. Course-selection tests cover case-insensitive titles, compound category
names, Quick Imports fallback, explicit course overrides, dry runs, and failures
that prevent audio generation and upload. Lesson patch tests cover moving and renaming lessons, required update
fields, ID validation, HTTP requests, and API errors with authorization redaction.
Course patch tests cover renaming courses, required titles, ID validation, HTTP
requests, and API errors with authorization redaction.
Merge tests cover source/destination argument order, required positive IDs, help,
moving lessons by ID, empty sources, and stopping on failure without reporting
success.
Course deletion tests cover dispatch, positive IDs, help, missing API keys,
DELETE requests, empty success responses, and errors with authorization redaction.
Lesson deletion tests cover dispatch, positive IDs, help, failed requests, DELETE
requests, empty success responses, and errors with authorization redaction.
Routine tests do not make paid API calls, real LingQ uploads, or deletions.

Format Clojure files:

```sh
bb fmt
```

Check formatting without modifying files:

```sh
clojure -M:fmt check src test scripts
```

## Code Layout

```text
src/lingq_lesson/core.clj                           CLI entrypoint and dispatch
src/lingq_lesson/url_cmd.clj                        URL options and orchestration
src/lingq_lesson/folder_cmd.clj                     Folder options and orchestration, transcript and cover
src/lingq_lesson/lesson.clj                         Shared narration and voice selection
src/lingq_lesson/lesson_options.clj                 Categories, course selection, JLPT mapping and assessment output
src/lingq_lesson/courses_cmd.clj                    Course listing
src/lingq_lesson/lessons_cmd.clj                    Course lesson listing and title formatting
src/lingq_lesson/merge_cmd.clj                      Course merge options and dispatch
src/lingq_lesson/patch_cmd.clj                      Lesson and course updates
src/lingq_lesson/delete_cmd.clj                     Course and lesson deletion
src/lingq_lesson/parser.clj                         Defuddle, text cleanup, image downloads
src/lingq_lesson/narration.clj                      Text preparation and chunking for narration
src/lingq_lesson/audio.clj                          PCM joining and MP3 encoding with FFmpeg
src/lingq_lesson/api.clj                            JSON, HTTP errors, header redaction
src/lingq_lesson/openai.clj                         Shared OpenAI configuration and errors
src/lingq_lesson/openai/article_classifier.clj      OpenAI Decisions client and classification
src/lingq_lesson/openai/category_classifier.clj     OpenAI category question
src/lingq_lesson/openai/jlpt_level_classifier.clj   OpenAI JLPT rubric
src/lingq_lesson/openai/description.clj             OpenAI Japanese descriptions
src/lingq_lesson/openai/image.clj                   OpenAI cover image generation
src/lingq_lesson/azure.clj                          Azure Speech configuration and errors
src/lingq_lesson/azure/text_to_speech.clj           Azure text-to-speech client and voices
src/lingq_lesson/typesafe.clj                       Shared TypeSafe configuration and errors
src/lingq_lesson/typesafe/article_classifier.clj    TypeSafe classification
src/lingq_lesson/typesafe/category_classifier.clj   TypeSafe category question
src/lingq_lesson/typesafe/jlpt_level_classifier.clj TypeSafe JLPT rubric
src/lingq_lesson/lingq.clj                          Import, polling, audio attachment, timestamps
scripts/test_runner.clj                             Babashka test runner
test/lingq_lesson/                                  Regression tests
.github/workflows/ci.yml                            GitHub Actions CI
```

## Current Defaults

- language: Japanese (`ja`) for LingQ API calls
- status: `private`
- level: estimated from article text unless `--jlpt-level` is supplied
- tags: extracted from article metadata
- voice: selected from the effective category unless `--voice` is provided; fallback `nanami`
- category: classified by the selected provider unless overridden by `--category`
- course: selected from the effective category unless `--course-id` is provided; fallback `Quick Imports`
- narration: Azure Speech HD voices, up to 1,500 characters per request
- classifier: `openai` using `gpt-6-luna`
- alternate classifier: `typesafe` using `jev-1.16.0`

Supported voices:

```text
masaru nanami
```

## Roadmap

See [the roadmap](docs/roadmap.md) for planned features and classifier evaluation follow-up.

## Notes

Generated lesson/media artifacts such as `.txt`, `.mp3`, `.srt`, and downloaded
images are ignored by Git.

The old standalone pipeline scripts have been removed. The supported workflow is
the app task:

```sh
bb lingq url <article-url>
bb lingq folder <folder-path>
```

## License

Licensed under the Apache License, Version 2.0. See [LICENSE](LICENSE).
