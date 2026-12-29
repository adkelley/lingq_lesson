# Roadmap

Implementation status was reviewed on December 29, 2026.

## Public lesson uploads

Add a `--public` flag to `bb lingq folder` and `bb lingq url` to publish the
uploaded lesson on LingQ. Both commands should upload privately by default.
Before reporting success, verify that LingQ saved the requested visibility.

## Possible companion command for local files

Consider `bb lingq file xx.txt` for importing a single transcript from a
directory containing other drafts. An optional local image path, as in
`bb lingq file xx.txt --image yy.jpeg`, would select the lesson cover.
Keep `folder` for lessons whose transcript and cover are already grouped.

## Implemented: Azure text-to-speech

Lessons are narrated with Azure Speech HD voices. They replaced OpenAI
`gpt-4o-mini-tts`, which OpenAI shuts down on January 6, 2027. OpenAI's suggested
replacement, `gpt-realtime-2.1-mini`, misread words in testing.

Masaru HD narrates politics, business, and sports. Nanami HD narrates everything
else. Hiragana readings after kanji are left out of the narration.

HD voices accept SSML for readings (`<sub>`), pauses (`<break>`), and dates and
numbers (`<say-as>`). They don't support speed, pitch, volume, emphasis, or
speaking styles. See [supported SSML](https://learn.microsoft.com/en-us/azure/ai-services/speech-service/high-definition-voices).

Possible follow-up:

- Add a small map of readings with `<sub>` if common words are misread.
- Try a lower `temperature` if narration varies too much between runs.
- Reconsider `enhancePronunciation` if names or abbreviations are often misread.
  On December 29, 2026, one article recorded with each voice showed no clear
  improvement in transcripts, so it is off.
- Listen to the joins between chunks in articles over 1,500 characters.

## Classifier quality follow-up

The app now uses 13 broad subject categories modeled on the Yomiuri navigation
provided during development. Both classifier providers share equivalent category
and difficulty rubrics. Different model outputs are not by themselves evidence
of a dispatch or parsing bug.

- Build a small reviewed set of Japanese articles to compare category and JLPT
  estimates. Include boundary cases such as science versus general reporting
  and N3 versus N2.
- Inspect probability distributions and confidence alongside the selected
  category and level; record the returned model version where available.
- TypeSafe explicitly says English is its primary training language and where
  accuracy is best. CJK support does not imply equal accuracy. See
  [language support](https://docs.typesafe.ai/models#language-support).
- Test option-order sensitivity when investigating TypeSafe disagreements;
  its [Jev 1.13 limitations](https://docs.typesafe.ai/model-jaggedness/jev-1.13#choice-option-order)
  document this behavior. Treat that warning as version-specific.
- Consider deriving categories from recognized Yomiuri URL sections, with model
  classification as a fallback. This is proposed work, not current behavior.

## Fix: TypeSafe error messages

When TypeSafe returns an error status, building the message fails with an arity
error and hides the real cause. `typesafe/status-message` takes one argument, but
`api/throw-response-error` passes two.

## Implemented: folder imports

`bb lingq folder <path>` creates a private Japanese lesson from exactly one
nonblank UTF-8 Markdown or text file (`.md` or `.txt`) and an optional JPEG or
PNG cover. File extensions are case-insensitive. The transcript filename supplies
the lesson title. Narration reads the title followed by the transcript, preserving
its paragraph breaks. When the folder has no cover, the import omits the image
unless `--generate-image` is given, which generates one and saves it in the folder.

- URL and folder imports share narration, voice selection, JLPT mapping and
  course selection. Folder mode supports OpenAI or TypeSafe assessment and
  overrides for category, level, course and voice.
- `--dry-run` prints the assessment and skips course lookup, cover reading,
  speech generation and upload.
- `--description` passes the user's description to LingQ. When it is omitted, the
  import generates a Japanese description.

## Future: direct file and text inputs

Folder import covers the local transcript workflow. Passing a transcript file
path directly or supplying the lesson text itself are still proposed inputs.
If those are added, revisit whether an `import` command with subcommands would
make input selection clearer. Account for both existing commands, `url` and
`folder`, when considering compatibility.

## Future: additional lesson languages

The current CLI is Japanese-only: LingQ imports use `ja`, course listing accepts
only `ja`, and difficulty uses JLPT. Explicit non-Japanese Defuddle language
metadata is rejected before image download, classification, or audio generation.
Missing metadata is allowed; reliable content-language detection remains future
work.

Before supporting French or another language:

- Add explicit language selection and verify extracted content matches it,
  including sources with missing or incorrect language metadata.
- Define a language-appropriate difficulty rubric (for example, investigate CEFR
  for French) and verify its mapping to LingQ levels. Do not reuse JLPT labels.
- Pass the selected language consistently to course listing, imports, assessment,
  and narration, and validate course compatibility.
- Evaluate native pronunciation and voice defaults for each supported language.
- Add mocked tests for language selection, mismatch rejection, and level mapping.

Keep Japanese as the default when expanding support. No additional language is
implemented or scheduled yet.
