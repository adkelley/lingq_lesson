(ns lingq-lesson.lesson
  (:require
   [lingq-lesson.openai.text-to-speech :as tts]))

(def ^:private status-output-lock (Object.))

(defn- println-status
  [msg]
  (locking status-output-lock
    (println msg)
    (flush)))

(def ^:private category->voice
  {"society" "alloy"
   "politics" "onyx"
   "business" "onyx"
   "sports" "echo"
   "international" "alloy"
   "regional" "alloy"
   "science-technology" "alloy"
   "culture" "nova"
   "lifestyle" "nova"
   "education-careers" "alloy"
   "health" "alloy"
   "weather" "alloy"
   "other" "alloy"})

(defn- resolve-voice
  [category]
  (get category->voice category "alloy"))

(defn create-audio!
  [text {:keys [title category voice]}]
  (let [voice (or voice (when category (resolve-voice category)))
        opts (cond-> {}
               voice (assoc :voice voice)
               category (assoc :category category))]
    (println-status (str "Creating audio for " title
                         (when category (str " with category: " category))
                         (when voice (str " and voice: " voice))))
    (tts/text-to-speech! text opts)))
