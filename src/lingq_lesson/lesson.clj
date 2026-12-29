(ns lingq-lesson.lesson
  (:require
   [lingq-lesson.azure.text-to-speech :as tts]))

(def ^:private status-output-lock (Object.))

(defn- println-status
  [msg]
  (locking status-output-lock
    (println msg)
    (flush)))

(def ^:private default-voice "nanami")

(def ^:private category->voice
  "Categories narrated by a voice other than default-voice.
  Categories missing from this map use default-voice."
  {"politics" "masaru"
   "business" "masaru"
   "sports" "masaru"})

(defn- resolve-voice
  "Returns the voice for the category, or default-voice if the category
  has no entry in category->voice or is nil."
  [category]
  (get category->voice category default-voice))

(defn create-audio!
  "Returns MP3 narration of the text.
  Uses the requested voice, or the category's voice if none is given."
  [text {:keys [title category voice]}]
  (let [voice (or voice (resolve-voice category))]
    (println-status (str "Creating audio for " title
                         (when category (str " with category: " category))
                         " and voice: " voice))
    (tts/text-to-speech! text {:voice voice})))
